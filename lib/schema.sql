create table if not exists accounts (
  id integer generated always as identity primary key,
  name text not null,
  email text unique not null,
  password_hash text not null,
  roles text[] not null default array['attendee'],
  active boolean not null default true,
  failed integer not null default 0,
  locked_until timestamptz
);
create table if not exists sessions (
  token_hash text primary key,
  account_id integer not null references accounts(id) on delete cascade,
  expires_at timestamptz not null
);
-- Existing sessions keep their current deadline. Only newly issued sessions get 12 hours.
alter table sessions add column if not exists absolute_expires_at timestamptz;
update sessions set absolute_expires_at=expires_at where absolute_expires_at is null;
alter table sessions alter column absolute_expires_at set default (now()+interval '12 hours');
alter table sessions alter column absolute_expires_at set not null;
create index if not exists sessions_expiry on sessions(expires_at);
create table if not exists venues (
  id integer generated always as identity primary key,
  name text unique not null,
  capacity integer not null check (capacity > 0)
);
create table if not exists events (
  id integer generated always as identity primary key,
  owner_id integer not null references accounts(id),
  venue_id integer not null references venues(id),
  title text not null,
  description text not null,
  category text not null,
  host text not null,
  starts_at timestamptz not null,
  ends_at timestamptz not null,
  deadline timestamptz not null,
  capacity integer not null check (capacity > 0),
  status text not null default 'draft' check (status in ('draft', 'pending', 'published')),
  submitted_at timestamptz,
  check (ends_at > starts_at and deadline <= starts_at)
);
create index if not exists events_status_start on events(status, starts_at);
create index if not exists events_category on events(category);
create index if not exists events_venue on events(venue_id);
create index if not exists events_owner_status on events(owner_id, status);
create table if not exists registrations (
  id integer generated always as identity primary key,
  event_id integer not null references events(id),
  account_id integer not null references accounts(id),
  status text not null,
  created_at timestamptz not null default clock_timestamp(),
  cancelled_at timestamptz,
  constraint registrations_cancellation_state_check check (
    (status in ('confirmed', 'waitlisted') and cancelled_at is null)
    or (status = 'cancelled' and cancelled_at is not null)
  )
);
alter table registrations add column if not exists cancelled_at timestamptz;
do $$
begin
  if not exists (select 1 from pg_constraint
    where conrelid='registrations'::regclass and conname='registrations_cancellation_state_check') then
    alter table registrations drop constraint if exists registrations_status_check,
      add constraint registrations_cancellation_state_check check (
        (status in ('confirmed', 'waitlisted') and cancelled_at is null)
        or (status = 'cancelled' and cancelled_at is not null)
      );
  end if;
end;
$$;
create unique index if not exists registrations_active_account_event
  on registrations(event_id, account_id) where status in ('confirmed', 'waitlisted');
alter table registrations drop constraint if exists registrations_event_id_account_id_key;
create index if not exists registrations_queue on registrations(event_id, status, id);
create table if not exists notifications (
  id integer generated always as identity primary key,
  account_id integer not null references accounts(id),
  event_id integer not null references events(id),
  kind text not null,
  message text not null,
  created_at timestamptz not null default now(),
  delivered_at timestamptz not null default now()
);
-- A transaction-owned delivery adapter for Spring's SQL operations and the local Node backend.
create or replace function public.deliver_in_app_notification(recipient integer, event_key integer, notice_kind text, notice_message text)
returns void language sql set search_path = pg_catalog, pg_temp
as $$
  insert into public.notifications(account_id, event_id, kind, message)
  values (recipient, event_key, notice_kind, notice_message);
$$;
revoke all on function public.deliver_in_app_notification(integer, integer, text, text) from public;

create table if not exists rate_limits (
  scope text not null,
  subject text not null,
  attempts timestamptz[] not null,
  last_seen timestamptz not null,
  primary key (scope, subject)
);
create index if not exists rate_limits_last_seen on rate_limits(last_seen);

create or replace function public.consume_rate_limit(p_scope text, p_subject text, p_limit integer)
returns boolean language plpgsql
set search_path = pg_catalog, pg_temp
as $$
declare
  checked_at timestamptz;
  recent timestamptz[];
begin
  perform pg_advisory_xact_lock(hashtextextended(p_scope || ':' || p_subject, 0));
  checked_at := clock_timestamp();
  select array(select attempt from unnest(attempts) as attempt
    where attempt > checked_at - interval '1 minute')
    into recent from public.rate_limits where scope=p_scope and subject=p_subject;
  if cardinality(recent) >= p_limit then
    return false;
  end if;
  insert into public.rate_limits(scope, subject, attempts, last_seen)
    values(p_scope, p_subject, array_append(recent, checked_at), checked_at)
    on conflict (scope, subject) do update
      set attempts=excluded.attempts, last_seen=excluded.last_seen;
  return true;
end;
$$;

create table if not exists audit_entries (
  id integer generated always as identity primary key,
  actor_id integer references accounts(id),
  action text not null,
  target text,
  outcome text not null,
  source_ip text,
  created_at timestamptz not null default now()
);
insert into venues (name, capacity) values
  ('Stamp Student Union', 120), ('Hornbake Library', 45),
  ('Iribe Center', 90), ('McKeldin Library', 36)
on conflict (name) do nothing;
