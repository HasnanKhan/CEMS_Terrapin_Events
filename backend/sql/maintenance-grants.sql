begin;

create schema if not exists cems_maintenance;
revoke all on schema cems_maintenance from public;

create or replace function cems_maintenance.cleanup_expired()
returns table (expired_sessions integer, stale_rate_limits integer)
language sql
security definer
set search_path = pg_catalog, pg_temp
as $$
    with cleared_sessions as (
        delete from public.sessions where token_hash in (
            select token_hash from public.sessions
            where expires_at <= statement_timestamp() or absolute_expires_at <= statement_timestamp()
            order by expires_at, token_hash limit 1000 for update skip locked
        )
        returning 1
    ), cleared_limits as (
        delete from public.rate_limits where (scope, subject) in (
            select scope, subject from public.rate_limits
            where last_seen < statement_timestamp() - interval '1 hour'
            order by last_seen, scope, subject limit 1000 for update skip locked
        )
        returning 1
    )
    select (select count(*)::int from cleared_sessions), (select count(*)::int from cleared_limits);
$$;

revoke all on function cems_maintenance.cleanup_expired() from public;
grant usage on schema cems_maintenance to terrapin_maintenance;
grant execute on function cems_maintenance.cleanup_expired() to terrapin_maintenance;

commit;
