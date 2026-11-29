begin;

create schema if not exists cems_auth;
revoke all on schema cems_auth from public;

create or replace function cems_auth.register_account(full_name text, requested_email text, encoded_password text)
returns boolean
language sql
security definer
set search_path = pg_catalog, pg_temp
as $$
    with created as (
        insert into public.accounts(name, email, password_hash)
        select full_name, requested_email, encoded_password
        where length(btrim(full_name)) between 1 and 100 and length(requested_email) <= 254
          and requested_email = lower(requested_email) and requested_email ~ '^[^[:space:]@]+@umd[.]edu$'
          and encoded_password ~ '^[$]argon2id[$]v=19[$]m=19456,t=2,p=1[$][a-zA-Z0-9+/]{22}[$][a-zA-Z0-9+/]{43}$'
        on conflict (email) do nothing returning id
    )
    select exists (select 1 from created);
$$;

-- Keep the account lock for the Java authentication transaction and password check.
create or replace function cems_auth.lock_login_account(requested_email text)
returns table (id integer, password_hash text, active boolean, locked boolean)
language sql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
    select a.id, a.password_hash, a.active, coalesce(a.locked_until > now(), false)
    from public.accounts a where a.email = requested_email and length(requested_email) <= 254
    for update;
$$;

create or replace function cems_auth.deny_login(account_key integer, request_ip inet)
returns text
language plpgsql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
declare
    subject record;
    attempts integer;
    outcome text := 'failed';
begin
    select a.id, a.active, a.failed, a.locked_until into subject
    from public.accounts a where a.id = account_key for update;
    if found then
        if subject.locked_until > now() then
            outcome := 'locked';
        elsif subject.active then
            attempts := (case when subject.locked_until is null then least(subject.failed, 5) else 0 end) + 1;
            update public.accounts set failed = attempts,
                locked_until = case when attempts >= 5 then now() + interval '15 minutes' end
            where id = subject.id;
            if attempts >= 5 then
                insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
                values (subject.id, 'account_lockout', subject.id::text, 'success', host(request_ip));
            end if;
        end if;
    end if;
    insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
    values (subject.id, 'login', subject.id::text, outcome, host(request_ip));
    return outcome;
end;
$$;

-- The authentication service calls this only after it verifies the password while holding the account lock.
create or replace function cems_auth.open_session(
    account_key integer, new_digest text, upgraded_hash text, request_ip inet
)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
begin
    if (new_digest ~ '^[0-9a-f]{64}$') is not true or (upgraded_hash is not null
        and upgraded_hash !~ '^[$]argon2id[$]v=19[$]m=19456,t=2,p=1[$][a-zA-Z0-9+/]{22}[$][a-zA-Z0-9+/]{43}$') then
        return false;
    end if;
    update public.accounts set failed = 0, locked_until = null,
        password_hash = coalesce(upgraded_hash, password_hash)
    where id = account_key and active and (locked_until is null or locked_until <= now())
        and (upgraded_hash is null or password_hash ~ '^[0-9a-f]{32}:[0-9a-f]{128}$');
    if not found then
        return false;
    end if;
    insert into public.sessions(token_hash, account_id, expires_at)
    values (new_digest, account_key, now() + interval '30 minutes');
    delete from public.sessions where token_hash in (
        select token_hash from public.sessions where expires_at <= now() for update skip locked
    );
    insert into public.audit_entries(actor_id, action, target, outcome, source_ip)
    values (account_key, 'login', account_key::text, 'success', host(request_ip));
    return true;
end;
$$;

create or replace function cems_auth.close_session(requested_hash text)
returns void
language sql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
    delete from public.sessions where token_hash = requested_hash and requested_hash ~ '^[0-9a-f]{64}$';
$$;

revoke all on function cems_auth.register_account(text, text, text),
    cems_auth.lock_login_account(text), cems_auth.deny_login(integer, inet),
    cems_auth.open_session(integer, text, text, inet), cems_auth.close_session(text) from public;
grant usage on schema cems_auth to terrapin_auth;
grant execute on function cems_auth.register_account(text, text, text),
    cems_auth.lock_login_account(text), cems_auth.deny_login(integer, inet),
    cems_auth.open_session(integer, text, text, inet), cems_auth.close_session(text) to terrapin_auth;

commit;
