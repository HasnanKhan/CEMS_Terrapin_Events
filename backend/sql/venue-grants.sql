begin;

create schema if not exists cems_venue;
revoke all on schema cems_venue from public;

create or replace function cems_venue.organizer_options(viewer_id integer, session_digest text)
returns table (id integer, name text, capacity integer)
language sql stable
security definer
set search_path = pg_catalog, pg_temp
as $$
    select v.id, v.name, v.capacity from public.venues v
    where exists (
        select 1 from public.sessions s join public.accounts a on a.id = s.account_id
        where s.token_hash = session_digest and session_digest ~ '^[0-9a-f]{64}$'
          and a.id = viewer_id and a.active and 'organizer' = any(a.roles)
          and least(s.expires_at, s.absolute_expires_at) > statement_timestamp()
    )
    order by v.name, v.id;
$$;

revoke all on function cems_venue.organizer_options(integer, text) from public;
grant usage on schema cems_venue to terrapin_event;
grant execute on function cems_venue.organizer_options(integer, text) to terrapin_event;

commit;
