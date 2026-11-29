begin;

-- The stable function applies authorization and reads personal data from one snapshot.
create or replace function cems_registration.read_registrations(
    requested_hash text, viewer_id integer, view_name text, event_key integer, page_number integer
)
returns jsonb
language plpgsql
stable
security definer
set search_path = pg_catalog, pg_temp
as $$
declare
    viewer record;
    event_details jsonb;
    entries jsonb;
begin
    select a.id, a.roles into viewer
    from public.sessions s join public.accounts a on a.id = s.account_id and a.active
    where a.id = viewer_id and s.token_hash = requested_hash and requested_hash ~ '^[0-9a-f]{64}$'
      and least(s.expires_at, s.absolute_expires_at) > statement_timestamp();
    if not found then
        return jsonb_build_object('result', 'SESSION_ENDED');
    end if;

    if view_name = 'roster' and event_key > 0 then
        select jsonb_build_object('id', e.id, 'title', e.title, 'starts_at', e.starts_at, 'status', e.status)
        into event_details
        from public.events e
        where e.id = event_key and ('administrator' = any(viewer.roles)
            or (e.owner_id = viewer.id and 'organizer' = any(viewer.roles)));
        if not found then
            return jsonb_build_object('result', 'ACCESS_DENIED');
        end if;
        select coalesce(jsonb_agg(jsonb_build_object('name', a.name, 'email', a.email,
                    'status', r.status, 'created_at', r.created_at) order by r.id), '[]'::jsonb)
        into entries
        from public.registrations r join public.accounts a on a.id = r.account_id
        where r.event_id = event_key and r.status in ('confirmed', 'waitlisted');
        return jsonb_build_object('result', 'OK', 'event', event_details, 'rows', entries);
    end if;

    if view_name = 'roster-list' and page_number > 0 then
        if ('administrator' = any(viewer.roles)) is not true then
            return jsonb_build_object('result', 'ACCESS_DENIED');
        end if;
        select coalesce(jsonb_agg(to_jsonb(summary) order by summary.starts_at desc, summary.id desc), '[]'::jsonb)
        into entries from (
            select e.id, e.title, e.starts_at, e.status from public.events e
            order by e.starts_at desc, e.id desc limit 13 offset (page_number::bigint - 1) * 12
        ) summary;
        return jsonb_build_object('result', 'OK', 'rows', entries);
    end if;

    if view_name = 'mine' or (view_name = 'mine-for-event' and event_key > 0) then
        if ('attendee' = any(viewer.roles)) is not true then
            return jsonb_build_object('result', 'ACCESS_DENIED');
        end if;
        select coalesce(jsonb_agg(to_jsonb(summary) order by summary.starts_at, summary.event_id), '[]'::jsonb)
        into entries from (
            select r.id, r.event_id, r.account_id, r.status, r.created_at, r.cancelled_at,
                e.title, e.starts_at, e.deadline, e.ends_at, e.status as event_status, v.name as venue,
                case when r.status = 'waitlisted' then (
                    select count(*)::int from public.registrations w
                    where w.event_id = r.event_id and w.status = 'waitlisted' and w.id <= r.id
                ) end as position
            from public.registrations r join public.events e on e.id = r.event_id
            join public.venues v on v.id = e.venue_id
            where r.account_id = viewer.id and r.status in ('confirmed', 'waitlisted')
              and (view_name = 'mine' or r.event_id = event_key)
        ) summary;
        return jsonb_build_object('result', 'OK', 'rows', entries);
    end if;

    return jsonb_build_object('result', 'INVALID_REQUEST');
end;
$$;

revoke all on function cems_registration.read_registrations(text, integer, text, integer, integer) from public;
grant execute on function cems_registration.read_registrations(text, integer, text, integer, integer) to terrapin_registration;

commit;
