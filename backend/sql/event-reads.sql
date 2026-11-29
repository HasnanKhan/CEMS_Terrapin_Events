begin;

create or replace function cems_event.read_events(
    operation text, target_id integer, viewer_id integer, session_digest text
)
returns jsonb
language plpgsql stable
security definer
set search_path = pg_catalog, pg_temp
as $$
declare
    viewer record;
    found_event record;
    items jsonb;
begin
    select a.id, a.roles into viewer
    from public.sessions s join public.accounts a on a.id = s.account_id
    where s.token_hash = session_digest and session_digest ~ '^[0-9a-f]{64}$'
      and a.id = viewer_id and a.active and least(s.expires_at, s.absolute_expires_at) > statement_timestamp();

    if operation = 'detail' then
        select e.id, e.owner_id, e.venue_id, e.title, e.description, e.category, e.host,
            e.starts_at, e.ends_at, e.deadline, e.capacity, e.status, v.name as venue
        into found_event
        from public.events e join public.venues v on v.id = e.venue_id where e.id = target_id;
        if not found then return jsonb_build_object('result', 'NOT_FOUND'); end if;
        if (found_event.status = 'published'
            or (viewer.id = found_event.owner_id and 'organizer' = any(viewer.roles))
            or (found_event.status = 'pending' and 'administrator' = any(viewer.roles))) is not true then
            return jsonb_build_object('result', 'DENIED');
        end if;
        return jsonb_build_object('result', 'OK', 'event', to_jsonb(found_event) || (
            select jsonb_build_object(
                'confirmed', count(*) filter (where r.status = 'confirmed'),
                'waiting', count(*) filter (where r.status = 'waitlisted')
            ) from public.registrations r where r.event_id = target_id and r.status in ('confirmed', 'waitlisted')
        ));
    end if;

    if operation = 'organizer' then
        if ('organizer' = any(viewer.roles)) is not true then return jsonb_build_object('result', 'DENIED'); end if;
        select jsonb_agg(to_jsonb(event) order by event.starts_at, event.id) into items from (
            select e.id, e.owner_id, e.title, e.starts_at, e.status, v.name as venue
            from public.events e join public.venues v on v.id = e.venue_id where e.owner_id = viewer.id
        ) event;
    elsif operation = 'queue' or operation = 'owners' then
        if ('administrator' = any(viewer.roles)) is not true then return jsonb_build_object('result', 'DENIED'); end if;
        if operation = 'queue' then
            select jsonb_agg(to_jsonb(event) order by event.submitted_at, event.id) into items from (
                select e.id, e.owner_id, e.title, e.status, e.submitted_at, a.name as organizer
                from public.events e join public.accounts a on a.id = e.owner_id
                where e.status = 'pending' and (target_id is null or e.owner_id = target_id)
            ) event;
        else
            select jsonb_agg(to_jsonb(owner) order by owner.name, owner.email) into items from (
                select distinct a.id, a.name, a.email from public.accounts a
                join public.events e on e.owner_id = a.id where e.status = 'pending'
            ) owner;
        end if;
    else
        return jsonb_build_object('result', 'INVALID_REQUEST');
    end if;
    return jsonb_build_object('result', 'OK', 'rows', coalesce(items, '[]'::jsonb));
end;
$$;

revoke all on function cems_event.read_events(text, integer, integer, text) from public;
grant execute on function cems_event.read_events(text, integer, integer, text) to terrapin_event;

commit;
