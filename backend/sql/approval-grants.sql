begin;

create schema if not exists cems_approval;
revoke all on schema cems_approval from public;

-- The approval login can only publish through this operation. The checks, status
-- change, and audit record share one transaction, including for direct SQL calls.
create or replace function cems_approval.publish_pending_event(requested_hash text, requested_event_id integer, request_ip inet)
returns text
language plpgsql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
declare
    approver_id integer;
    permitted boolean;
    subject record;
    checked_at timestamptz;
begin
    select a.id, a.active and 'administrator' = any(a.roles)
    into approver_id, permitted
    from public.sessions s
    join public.accounts a on a.id = s.account_id
    where s.token_hash = requested_hash and requested_hash ~ '^[0-9a-f]{64}$'
      and least(s.expires_at, s.absolute_expires_at) > clock_timestamp()
    for no key update of a;
    if not found then
        return 'SESSION_ENDED';
    end if;
    if not permitted then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (approver_id, 'approve', requested_event_id::text, 'denied', host(request_ip));
        return 'ACCESS_DENIED';
    end if;

    -- Preserve the existing write lock order: account, event, then session.
    begin
        perform set_config('lock_timeout', '1s', true);
        select e.id, e.owner_id, e.title, e.status, e.starts_at, e.deadline into subject
        from public.events e where e.id = requested_event_id for update;
        perform set_config('lock_timeout', '1500ms', true);
    exception when lock_not_available then
        return 'EVENT_BUSY';
    end;
    if not exists (
        with locked as materialized (
            select s.expires_at, s.absolute_expires_at
            from public.sessions s
            where s.token_hash = requested_hash and s.account_id = approver_id for key share
        )
        select 1 from locked where least(expires_at, absolute_expires_at) > clock_timestamp()
    ) then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (approver_id, 'approve', requested_event_id::text, 'denied', host(request_ip));
        return 'SESSION_ENDED';
    end if;

    if subject.id is null then
        return 'EVENT_NOT_FOUND';
    end if;
    checked_at := clock_timestamp();
    if subject.starts_at <= checked_at then
        return 'EVENT_STARTED';
    end if;
    if subject.status <> 'pending' or subject.deadline <= checked_at then
        return 'APPROVAL_CLOSED';
    end if;

    update public.events set status = 'published' where id = requested_event_id;
    insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
    values (approver_id, 'event_approval', requested_event_id::text, 'success', host(request_ip));
    insert into public.notifications(account_id, event_id, kind, message)
    values (subject.owner_id, subject.id, 'approved', 'Your event ' || subject.title || ' was approved and published.');
    return 'PUBLISHED';
end;
$$;

revoke all on function cems_approval.publish_pending_event(text, integer, inet) from public;
grant usage on schema cems_approval to terrapin_approval;
grant execute on function cems_approval.publish_pending_event(text, integer, inet) to terrapin_approval;

commit;
