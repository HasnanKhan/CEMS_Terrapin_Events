begin;

create schema if not exists cems_registration;
revoke all on schema cems_registration from public;

-- Called by the seat transaction after it locks the event row.
create or replace function cems_registration.promote_waiting(event_key integer, seats integer, event_title text)
returns void
language sql
set search_path = pg_catalog, pg_temp
as $$
    with promoted as (
        update public.registrations
        set status = 'confirmed'
        where id in (
            select id from public.registrations
            where event_id = event_key and status = 'waitlisted'
            order by id limit seats
        )
        returning account_id
    )
    insert into public.notifications(account_id, event_id, kind, message)
    select account_id, event_key, 'promoted', 'A seat opened for ' || event_title || '. You’re confirmed.'
    from promoted;
$$;

create or replace function cems_registration.change_seats(
    requested_hash text, operation text, target_id integer, expected_status text, requested_capacity integer, request_ip inet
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
    event_key integer := target_id;
    subject record;
    target_registration record;
    registration_key integer;
    registration_state text;
    confirmed integer;
    position integer;
    checked_at timestamptz;
begin
    if operation is null or operation not in ('register', 'cancel', 'capacity') or target_id is null or target_id < 1
       or (expected_status is not null and (operation <> 'cancel' or expected_status not in ('confirmed', 'waitlisted')))
       or (operation = 'capacity' and (requested_capacity is null or requested_capacity < 1))
       or (operation <> 'capacity' and requested_capacity is not null) then
        return jsonb_build_object('result', 'INVALID_REQUEST');
    end if;
    audit_action := case operation when 'register' then 'registration_create'
                                   when 'cancel' then 'registration_cancel' else 'capacity' end;

    -- Use the same write lock order as the existing application: account, event, session.
    select a.id, a.active and (case when operation = 'capacity' then 'organizer' else 'attendee' end) = any(a.roles)
    into actor, permitted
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

    if operation = 'cancel' then
        select r.event_id, r.account_id into target_registration from public.registrations r where r.id = target_id;
        if not found then
            return jsonb_build_object('result', 'REGISTRATION_MISSING');
        end if;
        if target_registration.account_id <> actor then
            insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
            values (actor, audit_action, target_id::text, 'denied', host(request_ip));
            return jsonb_build_object('result', 'ACCESS_DENIED');
        end if;
        event_key := target_registration.event_id;
    end if;

    begin
        perform set_config('lock_timeout', '1s', true);
        select e.owner_id, e.title, e.status, e.starts_at, e.deadline, e.capacity, v.capacity as venue_capacity
        into subject from public.events e join public.venues v on v.id = e.venue_id
        where e.id = event_key for update of e;
        perform set_config('lock_timeout', '1500ms', true);
    exception when lock_not_available then
        return jsonb_build_object('result', 'EVENT_BUSY');
    end;

    if not exists (
        with locked as materialized (
            select s.expires_at, s.absolute_expires_at
            from public.sessions s where s.token_hash = requested_hash and s.account_id = actor for key share
        )
        select 1 from locked where least(expires_at, absolute_expires_at) > clock_timestamp()
    ) then
        insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
        values (actor, audit_action, target_id::text, 'denied', host(request_ip));
        return jsonb_build_object('result', 'SESSION_ENDED');
    end if;
    if subject.owner_id is null then
        return jsonb_build_object('result', 'EVENT_MISSING');
    end if;

    checked_at := clock_timestamp();
    if operation = 'capacity' then
        if subject.owner_id <> actor then
            insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
            values (actor, audit_action, event_key::text, 'denied', host(request_ip));
            return jsonb_build_object('result', 'NOT_OWNER');
        end if;
        if subject.starts_at <= checked_at then
            return jsonb_build_object('result', 'EVENT_STARTED');
        end if;
        select count(*) into confirmed from public.registrations r where r.event_id = event_key and r.status = 'confirmed';
        if subject.status <> 'published' or requested_capacity < confirmed or requested_capacity > subject.venue_capacity then
            return jsonb_build_object('result', 'BAD_CAPACITY');
        end if;
        update public.events set capacity = requested_capacity where id = event_key;
        if requested_capacity > confirmed then
            perform cems_registration.promote_waiting(event_key, requested_capacity - confirmed, subject.title);
        end if;
        return jsonb_build_object('result', 'CAPACITY_UPDATED');
    end if;

    if operation = 'cancel' then
        if subject.status <> 'published' or subject.starts_at <= checked_at then
            return jsonb_build_object('result', 'CANCELLATION_CLOSED');
        end if;
        select r.status into registration_state from public.registrations r
        where r.id = target_id and r.event_id = event_key and r.account_id = actor
          and r.status in ('confirmed', 'waitlisted') and (expected_status is null or r.status = expected_status);
        if not found then
            return jsonb_build_object('result', case when expected_status is null
                then 'NO_ACTIVE_REGISTRATION' else 'STATE_CHANGED' end);
        end if;
        update public.registrations set status = 'cancelled', cancelled_at = clock_timestamp() where id = target_id;
        if registration_state = 'confirmed' then
            perform cems_registration.promote_waiting(event_key, 1, subject.title);
        end if;
        insert into public.notifications(account_id, event_id, kind, message)
        values (actor, event_key, 'cancelled', case when registration_state = 'waitlisted'
            then 'You left the waitlist for ' || subject.title || '.'
            else 'Your registration for ' || subject.title || ' was cancelled.' end);
        return jsonb_build_object('result', case when registration_state = 'waitlisted' then 'LEFT_WAITLIST' else 'CANCELLED' end,
                                  'id', target_id, 'status', 'cancelled');
    end if;

    if subject.status <> 'published' or subject.starts_at <= checked_at or subject.deadline <= checked_at then
        return jsonb_build_object('result', 'REGISTRATION_CLOSED');
    end if;
    select count(*) into confirmed from public.registrations r where r.event_id = event_key and r.status = 'confirmed';
    registration_state := case when confirmed < subject.capacity then 'confirmed' else 'waitlisted' end;
    insert into public.registrations(event_id, account_id, status)
    values (event_key, actor, registration_state)
    on conflict (event_id, account_id) where status in ('confirmed', 'waitlisted') do nothing
    returning id into registration_key;
    if not found then
        return jsonb_build_object('result', 'DUPLICATE_REGISTRATION');
    end if;
    if registration_state = 'confirmed' then
        insert into public.notifications(account_id, event_id, kind, message)
        values (actor, event_key, 'confirmed', 'You’re registered for ' || subject.title || '.');
        return jsonb_build_object('result', 'CONFIRMED', 'id', registration_key, 'status', 'confirmed');
    end if;
    select count(*) into position from public.registrations r where r.event_id = event_key and r.status = 'waitlisted';
    insert into public.notifications(account_id, event_id, kind, message)
    values (actor, event_key, 'waitlisted', 'You joined the waitlist for ' || subject.title || ' at position ' || position || '.');
    return jsonb_build_object('result', 'WAITLISTED', 'id', registration_key, 'status', 'waitlisted', 'position', position);
end;
$$;

revoke all on function cems_registration.promote_waiting(integer, integer, text) from public;
revoke all on function cems_registration.change_seats(text, text, integer, text, integer, inet) from public;
grant usage on schema cems_registration to terrapin_registration;
grant execute on function cems_registration.change_seats(text, text, integer, text, integer, inet) to terrapin_registration;

commit;
