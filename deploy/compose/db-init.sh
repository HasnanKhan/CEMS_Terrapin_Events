#!/usr/bin/env bash
set -eu

psql --no-psqlrc --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set ON_ERROR_STOP=1 <<'SQL'
\getenv runtime_password DEMO_RUNTIME_PASSWORD
\getenv catalog_password DEMO_CATALOG_PASSWORD
\getenv identity_password DEMO_IDENTITY_PASSWORD
\getenv approval_password DEMO_APPROVAL_PASSWORD
\getenv registration_password DEMO_REGISTRATION_PASSWORD
\getenv events_password DEMO_EVENTS_PASSWORD
\getenv inbox_password DEMO_INBOX_PASSWORD
\getenv maintenance_password DEMO_MAINTENANCE_PASSWORD
\getenv accounts_password DEMO_ACCOUNTS_PASSWORD
\getenv auth_password DEMO_AUTH_PASSWORD
\getenv rate_password DEMO_RATE_PASSWORD
\getenv audit_password DEMO_AUDIT_PASSWORD

select format('CREATE ROLE %I LOGIN NOINHERIT PASSWORD %L', role_name, secret)
from (values ('terrapin_runtime', :'runtime_password'),
             ('terrapin_catalog', :'catalog_password'),
             ('terrapin_identity', :'identity_password'),
             ('terrapin_approval', :'approval_password'),
             ('terrapin_registration', :'registration_password'),
             ('terrapin_event', :'events_password'),
             ('terrapin_notification', :'inbox_password'),
             ('terrapin_maintenance', :'maintenance_password'),
             ('terrapin_account_admin', :'accounts_password'),
             ('terrapin_auth', :'auth_password'),
             ('terrapin_rate', :'rate_password'),
             ('terrapin_audit', :'audit_password')) roles(role_name, secret)
where not exists (select 1 from pg_roles where rolname = role_name)
\gexec

\i /opt/cems/schema.sql
\i /opt/cems/runtime-grants.sql
\i /opt/cems/catalog-grants.sql
\i /opt/cems/identity-grants.sql
\i /opt/cems/approval-grants.sql
\i /opt/cems/registration-grants.sql
\i /opt/cems/registration-reads.sql
\i /opt/cems/event-management-grants.sql
\i /opt/cems/event-reads.sql
\i /opt/cems/venue-grants.sql
\i /opt/cems/notification-grants.sql
\i /opt/cems/maintenance-grants.sql
\i /opt/cems/account-administration-grants.sql
\i /opt/cems/authentication-grants.sql
\i /opt/cems/rate-limit-grants.sql
\i /opt/cems/audit-grants.sql
SQL
