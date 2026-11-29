# Spring Boot backend

Spring Boot 3 runs on Java 21. In production, Next.js calls it through a private Vercel service binding. Spring uses restricted PostgreSQL roles on Neon.

[Local catalog](#run-locally) · [Docker Compose demo](#docker-compose-demo) · [Service settings](#service-settings) · [Vercel rollout](#production-rollout) · [Java and browser tests](#verify)

## Run locally

Use the Compose demo for the full stack. The steps below run the Spring catalog with Java 21 and local PostgreSQL. [Compose demo](#docker-compose-demo)

1. Apply the [schema](../lib/schema.sql) as the database owner. Create a separate `terrapin_catalog` login and apply the [catalog grants](sql/catalog-grants.sql).
2. Set `CEMS_DB_URL` to a JDBC URL such as `jdbc:postgresql://127.0.0.1:5432/terrapin`. Set `CEMS_DB_USER=terrapin_catalog` and supply `CEMS_DB_PASSWORD` outside Git.
3. From `backend/`, run `./mvnw spring-boot:run` on macOS or Linux or `.\mvnw.cmd spring-boot:run` on Windows. Spring binds to `127.0.0.1:8080` by default.

Spring exposes `/actuator/health/liveness` and `/actuator/health/readiness`. Readiness checks the catalog database. Exercise protected flows separately when verifying their connections.

## Public event API

These routes are available directly on the local Spring service. The live deployment routes public requests through Next.js.

| Method and path | Response |
| --- | --- |
| `GET /api/events` | Up to 12 upcoming or ongoing published events per page, sorted by start time and ID. `q` searches titles and descriptions. `category` and numeric `venue` are exact filters. Pages start at 1. Invalid or repeated parameters return 400. |
| `GET /api/events/{id}` | Published event details and seat counts. Missing, draft, and pending events return 404. |
| `GET /api/venues` | Venue IDs and names sorted by name. |

The catalog login reads restricted views. An unavailable catalog returns 503. For registration, cancellation, and roster from the public Next.js app, see the [REST contract](../README.md#registration-and-roster-api).

## Docker Compose demo

Run these commands from the repository root with Docker running.

```sh
./scripts/compose-demo.sh up --build --wait
./scripts/compose-demo.sh login
./scripts/compose-demo.sh verify
```

Open [localhost:8443](https://localhost:8443). Import `deploy/compose/.local/ca.crt` into a dedicated demo browser profile to trust local HTTPS. Port 8088 redirects to HTTPS.

The stack runs Nginx, Next.js, two Spring instances, and PostgreSQL 16 with four fictional events. Nginx provides HTTPS and routes internal app requests to Spring. The verification script checks health, registration request guards, and continuity with a Spring instance stopped. `./scripts/compose-demo.sh down` stops the stack and keeps data. Keep `deploy/compose/.local/` with the database volume.

## Service settings

Apply the schema first, then the SQL for each role in the order shown in [Spring CI](../.github/workflows/spring-backend.yml). Each protected service uses its own database role and 32-byte bearer secret encoded as 64 lowercase hexadecimal characters. Keep credentials in server-side environment settings.

For each prefix below, set `CEMS_<PREFIX>_ENABLED=true`, `CEMS_<PREFIX>_DB_URL`, `CEMS_<PREFIX>_DB_PASSWORD`, and `CEMS_<PREFIX>_SERVICE_TOKEN` on Spring. Set the matching `SPRING_<PREFIX>_SERVICE_TOKEN` on Next.js. Session resolution also needs `CEMS_SESSION_DB_USER=terrapin_identity`.

| Prefix | Database login | Capability and grants |
| --- | --- | --- |
| `SESSION` | `terrapin_identity` | [Validate and renew a session](sql/identity-grants.sql) |
| `AUTH` | `terrapin_auth` | [Signup, sign-in, and sign-out](sql/authentication-grants.sql) |
| `ACCOUNTS` | `terrapin_account_admin` | [Directory, roles, and activation](sql/account-administration-grants.sql) |
| `EVENTS` | `terrapin_event` | [Drafts and submissions](sql/event-management-grants.sql) · [Event views](sql/event-reads.sql) · [Venue options](sql/venue-grants.sql) |
| `APPROVAL` | `terrapin_approval` | [Publish and record the audit entry and organizer notice](sql/approval-grants.sql) |
| `REGISTRATION` | `terrapin_registration` | [Seats, cancellations, and promotions](sql/registration-grants.sql) · [My Events and rosters](sql/registration-reads.sql) |
| `INBOX` | `terrapin_notification` | [Read the active account’s latest 100 notices](sql/notification-grants.sql) |
| `RATE` | `terrapin_rate` | [Enforce rolling request limits](sql/rate-limit-grants.sql) |
| `AUDIT` | `terrapin_audit` | [Append ingress denials and throttling events](sql/audit-grants.sql) |
| `MAINTENANCE` | `terrapin_maintenance` | [Purge expired sessions and stale request counters](sql/maintenance-grants.sql) |

Vercel injects `SPRING_BACKEND_URL` through the private binding. For standalone staging, each adapter also accepts a `SPRING_<PREFIX>_URL` override. The standalone catalog uses `SPRING_CATALOG_URL`. Use HTTPS for hosted origins, match `SELF_SIGNUP_ENABLED` across both services, and set a server-only `CRON_SECRET` on Next.js for cleanup.

[Spring environment reference](src/main/resources/application.properties) · [Next.js environment example](../.env.example) · [Map a workflow to code](../docs/README.md#follow-a-feature-from-the-ui-to-spring)

## Vercel Spring preview

Use an isolated Neon database and a Vercel preview project with Deployment Protection and Services enabled. Apply the schema and grants, then configure the [service settings](#service-settings) in the Preview environment. Set `PORT=8080` on Spring. Use a Neon JDBC URL with `sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`. Full Spring mode runs Next.js without a database connection.

From the repository root, deploy a committed snapshot with the [preview manifest](../deploy/vercel/spring-preview.json).

```sh
preview_dir=$(mktemp -d)
git archive HEAD | tar -xf - -C "$preview_dir"
cp "$preview_dir/deploy/vercel/spring-preview.json" "$preview_dir/vercel.json"
(cd "$preview_dir" && vercel deploy --project terrapin-spring-preview --environment preview)
```

Check `/api/health`, then use fictional records to exercise sign-in, approval, registration, promotion, inbox access, and authenticated cleanup.

### Production rollout

The [production manifest](../vercel.json) routes public traffic to Next.js, binds Spring privately, and schedules daily cleanup. The Vercel project is `cemsterrapinevents`.

1. Use production-only runtime credentials and test the release on Preview first. Stage a candidate with `vercel deploy --prod --skip-domain`, then smoke-test it.
2. Promote the candidate with `vercel promote <deployment-id>`. Retain the last working release for rollback.
3. For upgrades that introduce a new SQL result such as `EVENT_BUSY`, deploy the compatible application before applying those SQL functions. Apply the schema before the grants. Before rolling back to an application that expects older results, restore the matching function definitions.

[Vercel staged deployments](https://vercel.com/docs/cli/deploying-from-cli#deploying-a-staged-production-build) · [Live demo checks](../docs/live-demo.md#live-workflow)

## Verify

- **Architecture checks** run from `backend/` with `./mvnw -Dtest=ArchitectureTest test` and require only Java and Maven.
- **Full backend checks** use the schema, runtime roles, grants, and fixtures listed in Spring CI. Prepare a second disposable database named `terrapin_maintenance_test` for cleanup fixtures. Set `CEMS_TEST_DB_OWNER_USER` and `CEMS_TEST_DB_OWNER_PASSWORD` to the disposable owner, then run `./mvnw clean verify`. JaCoCo enforces 80% aggregate Java line coverage.
- **Full-stack CI** starts Next.js without database credentials to exercise Spring sign-in, approval, registration, account access, roster, and cleanup. It also runs outage checks for the catalog and registration.

[Spring CI and fixtures](../.github/workflows/spring-backend.yml) · [Recorded results](../docs/prototype-verification.md#test-plan-and-evidence)
