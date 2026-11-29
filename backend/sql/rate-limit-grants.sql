begin;

create schema if not exists cems_rate;
revoke all on schema cems_rate from public;

-- The deployed counter and its advisory lock are shared with the Next.js fallback.
create or replace function cems_rate.consume(request_scope text, subject_digest text)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog, pg_temp
set lock_timeout = '1500ms'
as $$
declare
    ceiling integer := case request_scope when 'login' then 20 when 'signup' then 5 when 'registration' then 10 end;
begin
    if ceiling is null or (subject_digest ~ '^[0-9a-f]{64}$') is not true then return false; end if;
    return public.consume_rate_limit(request_scope, subject_digest, ceiling);
end;
$$;

revoke all on function cems_rate.consume(text, text) from public;
grant usage on schema cems_rate to terrapin_rate;
grant execute on function cems_rate.consume(text, text) to terrapin_rate;

commit;
