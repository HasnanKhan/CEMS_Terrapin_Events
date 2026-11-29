begin;

create schema if not exists cems_event;
revoke all on schema cems_event from public;

create or replace function cems_event.manage_draft(
    requested_hash text, operation text, target_id integer, draft jsonb, request_ip inet
)
returns jsonb
language plpgsql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
declare
    actor integer;
    permitted boolean;
    audit_action text;
    subject record;
    checked_at timestamptz;
    draft_venue integer;
    draft_capacity integer;
    venue_capacity integer;
    starts_local timestamp;
    ends_local timestamp;
    deadline_local timestamp;
    start_time timestamptz;
    end_time timestamptz;
    deadline_time timestamptz;
    saved_id integer;
begin
    if operation is null or operation not in ('save', 'submit') or target_id < 1
        or (operation = 'submit' and target_id is null) then
        return jsonb_build_object('result', 'INVALID_REQUEST');
    end if;
    audit_action := case operation when 'save' then 'draft_save' else 'submit' end;
    select a.id, a.active and 'organizer' = any(a.roles) into actor, permitted
    from public.sessions s join public.accounts a on a.id = s.account_id
    where s.token_hash = requested_hash and requested_hash ~ '^[0-9a-f]{64}$'
      and least(s.expires_at, s.absolute_expires_at) > clock_timestamp()
    for no key update of a;
    if not found then
        return jsonb_build_object('result', 'SESSION_ENDED');
    end if;
    if permitted is not true then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (actor, audit_action, target_id::text, 'denied', host(request_ip));
        return jsonb_build_object('result', 'ACCESS_DENIED');
    end if;

    if target_id is not null then
        begin
            perform set_config('lock_timeout', '1s', true);
            select e.owner_id, e.status, e.starts_at, e.deadline into subject
            from public.events e where e.id = target_id for update;
            perform set_config('lock_timeout', '1500ms', true);
        exception when lock_not_available then
            return jsonb_build_object('result', 'EVENT_BUSY');
        end;
    end if;
    if not exists (
        with locked as materialized (
            select s.expires_at, s.absolute_expires_at from public.sessions s
            where s.token_hash = requested_hash and s.account_id = actor for key share
        )
        select 1 from locked where least(expires_at, absolute_expires_at) > clock_timestamp()
    ) then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (actor, audit_action, target_id::text, 'denied', host(request_ip));
        return jsonb_build_object('result', 'SESSION_ENDED');
    end if;
    if target_id is not null then
        if subject.owner_id is null then
            return jsonb_build_object('result', 'NOT_FOUND');
        end if;
        if subject.owner_id <> actor then
            insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
            values (actor, audit_action, target_id::text, 'denied', host(request_ip));
            return jsonb_build_object('result', 'NOT_OWNER');
        end if;
    end if;

    checked_at := clock_timestamp();
    if operation = 'submit' then
        if subject.starts_at <= checked_at then
            return jsonb_build_object('result', 'EVENT_STARTED');
        end if;
        if subject.status <> 'draft' or subject.deadline <= checked_at then
            return jsonb_build_object('result', 'SUBMISSION_CLOSED');
        end if;
        -- The account lock serializes submissions for the five-pending limit.
        if exists (select 1 from public.events e where e.owner_id = actor and e.status = 'pending' offset 4 limit 1) then
            return jsonb_build_object('result', 'PENDING_LIMIT');
        end if;
        update public.events set status = 'pending', submitted_at = now() where id = target_id;
        return jsonb_build_object('result', 'SUBMITTED', 'id', target_id);
    end if;

    if target_id is not null then
        if subject.status <> 'draft' then
            return jsonb_build_object('result', 'DRAFT_CLOSED');
        end if;
    end if;
    if (jsonb_typeof(draft->'title') = 'string' and jsonb_typeof(draft->'description') = 'string'
        and jsonb_typeof(draft->'host') = 'string'
        and jsonb_typeof(draft->'venue') = 'number' and jsonb_typeof(draft->'capacity') = 'number'
        and length(btrim(draft->>'title')) between 1 and 120
        and length(btrim(draft->>'description')) between 1 and 4000
        and length(btrim(draft->>'host')) between 1 and 120
        and draft->>'category' in ('Academic', 'Arts & Culture', 'Community', 'Sports & Recreation', 'Technology', 'Other')
        and (draft->>'venue') ~ '^[1-9][0-9]{0,9}$' and (draft->>'capacity') ~ '^[1-9][0-9]{0,9}$') is not true then
        return jsonb_build_object('result', 'INVALID_REQUEST');
    end if;
    begin
        draft_venue := (draft->>'venue')::integer;
        draft_capacity := (draft->>'capacity')::integer;
    exception when numeric_value_out_of_range then
        return jsonb_build_object('result', 'INVALID_REQUEST');
    end;
    select v.capacity into venue_capacity from public.venues v where v.id = draft_venue;
    if venue_capacity is null or draft_capacity > venue_capacity then
        return jsonb_build_object('result', 'BAD_CAPACITY');
    end if;
    if ((draft->>'starts') ~ '^20[0-9]{2}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}$'
        and (draft->>'ends') ~ '^20[0-9]{2}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}$'
        and (draft->>'deadline') ~ '^20[0-9]{2}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}$') is not true then
        return jsonb_build_object('result', 'INVALID_DATES');
    end if;
    begin
        starts_local := (draft->>'starts')::timestamp;
        ends_local := (draft->>'ends')::timestamp;
        deadline_local := (draft->>'deadline')::timestamp;
    exception when invalid_datetime_format or datetime_field_overflow then
        return jsonb_build_object('result', 'INVALID_DATES');
    end;
    start_time := starts_local at time zone 'America/New_York';
    end_time := ends_local at time zone 'America/New_York';
    deadline_time := deadline_local at time zone 'America/New_York';
    if start_time <= clock_timestamp() or end_time <= start_time or deadline_time > start_time
        or to_char(starts_local, 'YYYY-MM-DD"T"HH24:MI') <> draft->>'starts'
        or to_char(ends_local, 'YYYY-MM-DD"T"HH24:MI') <> draft->>'ends'
        or to_char(deadline_local, 'YYYY-MM-DD"T"HH24:MI') <> draft->>'deadline'
        or start_time at time zone 'America/New_York' <> starts_local
        or end_time at time zone 'America/New_York' <> ends_local
        or deadline_time at time zone 'America/New_York' <> deadline_local then
        return jsonb_build_object('result', 'INVALID_DATES');
    end if;
    if target_id is null then
        insert into public.events(owner_id, venue_id, title, description, category, host, starts_at, ends_at, deadline, capacity)
        values(actor, draft_venue, draft->>'title', draft->>'description', draft->>'category', draft->>'host',
            start_time, end_time, deadline_time, draft_capacity) returning id into saved_id;
    else
        update public.events set (venue_id, title, description, category, host, starts_at, ends_at, deadline, capacity) =
            (draft_venue, draft->>'title', draft->>'description', draft->>'category', draft->>'host',
            start_time, end_time, deadline_time, draft_capacity) where id = target_id;
        saved_id := target_id;
    end if;
    return jsonb_build_object('result', 'SAVED', 'id', saved_id);
end;
$$;

revoke all on function cems_event.manage_draft(text, text, integer, jsonb, inet) from public;
grant usage on schema cems_event to terrapin_event;
grant execute on function cems_event.manage_draft(text, text, integer, jsonb, inet) to terrapin_event;

commit;
