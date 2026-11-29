begin;

create schema if not exists cems_account_admin;
revoke all on schema cems_account_admin from public;

create or replace function cems_account_admin.directory(requested_hash text, viewer_id integer)
returns jsonb
language sql
stable
security definer
set search_path = pg_catalog, pg_temp
as $$
    select jsonb_build_object('result', 'OK', 'rows', coalesce((
        select jsonb_agg(jsonb_build_object('id', a.id, 'name', a.name, 'email', a.email,
            'roles', a.roles, 'active', a.active) order by a.name, a.email)
        from public.accounts a
    ), '[]'::jsonb))
    from public.sessions s join public.accounts viewer on viewer.id = s.account_id
    where viewer.id = viewer_id and viewer.active and 'system_admin' = any(viewer.roles)
      and s.token_hash = requested_hash and requested_hash ~ '^[0-9a-f]{64}$'
      and least(s.expires_at, s.absolute_expires_at) > statement_timestamp();
$$;

create or replace function cems_account_admin.update_account(
    requested_hash text, viewer_id integer, target_id integer, choices jsonb, enabled boolean, request_ip inet
)
returns jsonb
language plpgsql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
declare
    subject record;
    permitted boolean;
    next_roles text[];
begin
    if target_id is null or target_id < 1 or enabled is null
        or jsonb_typeof(choices) is distinct from 'array' then
        return jsonb_build_object('result', 'INVALID_REQUEST');
    end if;
    if exists (select 1 from jsonb_array_elements_text(choices) chosen(role_name)
        where role_name is null or role_name not in ('organizer', 'administrator', 'system_admin')) then
        return jsonb_build_object('result', 'INVALID_REQUEST');
    end if;
    next_roles := array['attendee'] || array(
        select r.role from unnest(array['organizer', 'administrator', 'system_admin']) with ordinality r(role, position)
        where choices ? r.role order by r.position
    );

    -- Share the legacy lock with Next.js so two concurrent writes cannot remove the last administrator.
    perform pg_advisory_xact_lock(215734);
    select a.id, a.active, a.roles into subject
    from public.accounts a where a.id = target_id for no key update;

    select viewer.active and 'system_admin' = any(viewer.roles) into permitted
    from public.accounts viewer join public.sessions s on s.account_id = viewer.id
    where viewer.id = viewer_id and s.token_hash = requested_hash and requested_hash ~ '^[0-9a-f]{64}$';
    if not found then
        return jsonb_build_object('result', 'SESSION_ENDED');
    end if;
    if permitted is not true then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (viewer_id, 'account_update', target_id::text, 'denied', host(request_ip));
        return jsonb_build_object('result', 'ACCESS_DENIED');
    end if;
    if not exists (
        with locked as materialized (
            select s.expires_at, s.absolute_expires_at from public.sessions s
            where s.token_hash = requested_hash and s.account_id = viewer_id for key share
        )
        select 1 from locked where least(expires_at, absolute_expires_at) > clock_timestamp()
    ) then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (viewer_id, 'account_update', target_id::text, 'denied', host(request_ip));
        return jsonb_build_object('result', 'SESSION_ENDED');
    end if;
    if subject.id is null then
        return jsonb_build_object('result', 'NOT_FOUND');
    end if;
    if (not enabled or not ('system_admin' = any(next_roles))) and not exists (
        select 1 from public.accounts a where a.id <> target_id and a.active and 'system_admin' = any(a.roles)
    ) then
        return jsonb_build_object('result', 'LAST_ADMIN');
    end if;

    update public.accounts set roles = next_roles, active = enabled where id = target_id;
    if not enabled then
        delete from public.sessions where account_id = target_id;
    end if;
    if cardinality(subject.roles) <> cardinality(next_roles) or (subject.roles @> next_roles) is not true then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (viewer_id, 'role_change', target_id::text, 'success', host(request_ip));
    end if;
    if subject.active <> enabled then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (viewer_id, case when enabled then 'account_activation' else 'account_deactivation' end,
            target_id::text, 'success', host(request_ip));
    end if;
    return jsonb_build_object('result', 'UPDATED');
end;
$$;

revoke all on function cems_account_admin.directory(text, integer) from public;
revoke all on function cems_account_admin.update_account(text, integer, integer, jsonb, boolean, inet) from public;
grant usage on schema cems_account_admin to terrapin_account_admin;
grant execute on function cems_account_admin.directory(text, integer),
    cems_account_admin.update_account(text, integer, integer, jsonb, boolean, inet) to terrapin_account_admin;

commit;
