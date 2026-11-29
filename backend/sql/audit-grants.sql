begin;

create schema if not exists cems_audit;
revoke all on schema cems_audit from public;

create or replace function cems_audit.record_ingress(
    actor_key integer, session_digest text, event_action text, event_target text, event_outcome text, request_ip text
)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
declare
    verified_actor integer;
begin
    if (case event_outcome
        when 'denied' then event_action in ('page_view', 'event_view', 'roster_view', 'roster_list',
            'draft_save', 'submit', 'approve', 'capacity', 'registration_create', 'registration_cancel', 'account_update',
            'unknown_action')
        when 'rate_limited' then event_action in ('login', 'signup', 'registration_create', 'registration_cancel')
        when 'invalid' then event_action = 'login'
        else false
    end) is not true or length(request_ip) > 45 then
        return false;
    end if;
    if (case
        when event_action = 'page_view' then event_target in ('my', 'inbox', 'organize', 'queue', 'rosters', 'accounts')
        when event_action in ('login', 'signup', 'roster_list', 'unknown_action') then event_target is null
        else event_target is null or event_target ~ '^[1-9][0-9]{0,9}$'
    end) is not true then
        return false;
    end if;
    if request_ip is not null and (request_ip !~ '^[0-9a-fA-F:.]+$' or not pg_input_is_valid(request_ip, 'inet')) then
        return false;
    end if;
    select a.id into verified_actor
    from public.sessions s join public.accounts a on a.id = s.account_id
    where a.id = actor_key and a.active and s.token_hash = session_digest and session_digest ~ '^[0-9a-f]{64}$'
      and least(s.expires_at, s.absolute_expires_at) > statement_timestamp();

    insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
    values (verified_actor, event_action, event_target, event_outcome, request_ip);
    return true;
end;
$$;

revoke all on function cems_audit.record_ingress(integer, text, text, text, text, text) from public;
grant usage on schema cems_audit to terrapin_audit;
grant execute on function cems_audit.record_ingress(integer, text, text, text, text, text) to terrapin_audit;

commit;
