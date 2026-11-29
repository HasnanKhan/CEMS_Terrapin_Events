#!/usr/bin/env bash
set -eu

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set ON_ERROR_STOP=1 <<'SQL'
\getenv runtime_password DEMO_RUNTIME_PASSWORD
\getenv catalog_password DEMO_CATALOG_PASSWORD
\getenv identity_password DEMO_IDENTITY_PASSWORD
\getenv approval_password DEMO_APPROVAL_PASSWORD

CREATE ROLE terrapin_runtime LOGIN NOINHERIT PASSWORD :'runtime_password';
CREATE ROLE terrapin_catalog LOGIN NOINHERIT PASSWORD :'catalog_password';
CREATE ROLE terrapin_identity LOGIN NOINHERIT PASSWORD :'identity_password';
CREATE ROLE terrapin_approval LOGIN NOINHERIT PASSWORD :'approval_password';

\i /opt/cems/schema.sql
\i /opt/cems/runtime-grants.sql
\i /opt/cems/catalog-grants.sql
\i /opt/cems/identity-grants.sql
\i /opt/cems/approval-grants.sql
SQL
