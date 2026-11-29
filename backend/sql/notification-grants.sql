begin;

create schema if not exists cems_notification;
revoke all on schema cems_notification from public;

create or replace function cems_notification.read_inbox(requested_hash text, viewer_id integer)
returns jsonb
language sql
stable
security definer
set search_path = pg_catalog, pg_temp
as $$
    select coalesce((
        select jsonb_agg(to_jsonb(notice) order by notice.id desc)
        from (
            select n.id, n.event_id, n.message, n.delivered_at
            from public.notifications n where n.account_id = a.id
            order by n.id desc limit 100
        ) notice
    ), '[]'::jsonb)
    from public.sessions s join public.accounts a on a.id = s.account_id and a.active
    where a.id = viewer_id and s.token_hash = requested_hash and requested_hash ~ '^[0-9a-f]{64}$'
      and least(s.expires_at, s.absolute_expires_at) > statement_timestamp();
$$;

revoke all on function cems_notification.read_inbox(text, integer) from public;
grant usage on schema cems_notification to terrapin_notification;
grant execute on function cems_notification.read_inbox(text, integer) to terrapin_notification;

commit;
