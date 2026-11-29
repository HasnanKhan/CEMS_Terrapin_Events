# Terrapin Events Spring backend

The backend uses Spring Boot 3 and Java 21. In production, Next.js calls Spring through a private Vercel service binding. Spring connects to Neon PostgreSQL through restricted database roles.

[Find a Java package](../docs/README.md#follow-a-feature-from-the-ui-to-spring) · [Docker Compose demo](#docker-compose-demo) · [Vercel rollout](#production-rollout) · [Run backend tests](#verify)

## Run locally

1. Create a local PostgreSQL database and apply the repository schema as the database owner. Follow the [local database setup](../README.md#run-locally). Create a separate `terrapin_catalog` login and apply [the read grants](sql/catalog-grants.sql) as the database owner.
2. Set `CEMS_DB_URL` to a JDBC URL such as `jdbc:postgresql://127.0.0.1:5432/terrapin`. Set `CEMS_DB_USER` and `CEMS_DB_PASSWORD` to the catalog login. Keep local credentials outside Git.
3. From `backend`, run `./mvnw spring-boot:run` on macOS or Linux, or `.\mvnw.cmd spring-boot:run` on Windows. The wrapper downloads a pinned Maven distribution. The service binds to `127.0.0.1:8080` by default.

Send a GET request to `/actuator/health/liveness` to check whether the service is running. `/actuator/health/readiness` also checks its PostgreSQL connection and returns HTTP 503 when the database is unavailable.

## Public event API

- `GET /api/events` returns `events`, `page`, and `hasNext`. It lists up to 12 published events that have yet to end, ordered by start time and event ID. The optional `q` filter matches a case-insensitive literal substring in the title or description. The optional `category` and `venue` filters match the exact category and numeric venue ID. Page numbers start at 1. Invalid or repeated filter values return HTTP 400.
- `GET /api/events/{id}` returns one published event with its registration deadline, capacity, confirmed count, and waitlist count. Past published events remain available by ID. Drafts, pending events, and missing events all return HTTP 404.
- `GET /api/venues` returns an array of public venue IDs and names, ordered by name.

The catalog login reads two owner-managed PostgreSQL views. The published-event view filters drafts and pending events at the database layer. The catalog login has no direct privileges on the underlying tables. The API returns an empty HTTP 503 when it cannot read the catalog.

When upgrading an existing Spring catalog database, take the Spring instance out of service, apply the updated grant script as owner, and start the matching JAR. The script revokes the grants used by the older Spring binary. The existing Next.js directory can serve traffic during the upgrade and rollback.

## Stage the event directory

Start Spring against the same PostgreSQL database as the staging Next.js app, using the separate catalog login. Set `SPRING_CATALOG_URL` in the Next.js server environment to the Spring origin. For local development use `http://127.0.0.1:8080`. Hosted staging requires an HTTPS origin. Restart Next.js after changing it.

This setting switches the Explore event list and venue filter to Spring. Event detail in the browser continues to use the Next.js service. If Spring is unavailable, Explore shows a temporary error. Clear the setting and restart or redeploy Next.js to switch the listing back to PostgreSQL reads through Next.js.

Monitor Spring's readiness probe separately when enabling only the catalog adapter. With the shared `SPRING_BACKEND_URL` binding, the Next.js `/api/health` route checks Spring readiness.

## Stage session resolution

Use an isolated staging database shared by Next.js and Spring. As the database owner, create a fresh SQL login named `terrapin_identity` with no role memberships and apply [the identity grants](sql/identity-grants.sql). Keep the existing catalog login separate. The identity login executes a single PostgreSQL function that checks and renews the current session and returns its account ID, name, email, and roles.

1. Set `CEMS_SESSION_ENABLED=true` on Spring, then set `CEMS_SESSION_DB_URL`, `CEMS_SESSION_DB_USER=terrapin_identity`, and `CEMS_SESSION_DB_PASSWORD`. For hosted PostgreSQL, use a JDBC URL with `sslmode=verify-full`.
2. Generate a random 32-byte service credential encoded as 64 lowercase hexadecimal characters. Set it as `CEMS_SESSION_SERVICE_TOKEN` on Spring and `SPRING_SESSION_SERVICE_TOKEN` on the staging Next.js server. Store both as server secrets.
3. Set `SPRING_SESSION_URL` on that Next.js server to the Spring origin. Use HTTPS in hosted environments. For local development, loopback HTTP is supported. Keep the internal route behind the staging service boundary and keep request headers out of logs.
4. Start Spring and then redeploy or restart Next.js. Sign in, open an authorized view, and sign out. Enable the catalog and session switches independently.

Next.js sends a session digest to `POST /internal/session/resolve` using the service credential. Spring renews the 30-minute idle deadline up to the existing absolute deadline and rejects revoked, expired, and inactive sessions. Next.js still issues and revokes the cookies, and event and account writes still recheck the session inside their transactions. An unavailable session service stops protected requests. To roll back, remove both Next.js session settings and redeploy. Existing sessions remain compatible with the local resolver.

Spring readiness checks the catalog connection. Verify the authenticated session route separately after enabling the identity connection. Keep these settings unset in production until staging verification is complete.

## Stage administrator approval

1. Create a separate SQL login named `terrapin_approval` with no role memberships in the shared staging database. Apply [the approval grants](sql/approval-grants.sql) through the database owner's direct connection. The login can execute one database function for approval.
2. Set `CEMS_APPROVAL_ENABLED=true`, `CEMS_APPROVAL_DB_URL`, and `CEMS_APPROVAL_DB_PASSWORD` on Spring. Use an HTTPS service origin and a JDBC connection with `sslmode=verify-full` in hosted staging. Put credentials in the environment and supply a JDBC URL without credential parameters.
3. Generate a separate 32-byte service credential encoded as 64 lowercase hexadecimal characters. Set it as `CEMS_APPROVAL_SERVICE_TOKEN` on Spring and `SPRING_APPROVAL_SERVICE_TOKEN` on Next.js. Set `SPRING_APPROVAL_URL` to the Spring origin. Keep the route behind the staging service boundary and omit sensitive headers from request logs.
4. Restart both services. Sign in as a staging administrator and approve a disposable pending event. Verify the event appears in Explore and a staging student can register. Spring readiness covers the catalog data source. This smoke test checks the approval connection.

The Next.js server calls `POST /api/events/{id}/decision` with `{"decision":"approve"}`, the service bearer, and a session digest. Spring handles the approval request and returns a result used by the Next.js form. PostgreSQL rechecks the active administrator session and event deadline, serializes competing approvals, and commits publication and its audit entry together. Only the approval action is part of this MVP endpoint.

If a request fails after it reaches Spring, the form asks the administrator to refresh and check the event status. To roll back the integration, remove both Next.js approval settings and redeploy. The existing Next.js implementation reads the same state.

## Stage registration and waitlisting

1. In the isolated staging database, create the `terrapin_registration` login with no role memberships and apply [the registration grants](sql/registration-grants.sql) as the database owner. The login can call a guarded database function that checks ownership, roles, and the current session while holding the event lock.
2. Set `CEMS_REGISTRATION_ENABLED=true`, `CEMS_REGISTRATION_DB_URL`, and `CEMS_REGISTRATION_DB_PASSWORD` on Spring. Generate a separate 64-character lowercase hexadecimal bearer token and set it as `CEMS_REGISTRATION_SERVICE_TOKEN` in Spring and `SPRING_REGISTRATION_SERVICE_TOKEN` in Next.js. Use the same verified JDBC configuration as approval.
3. For a standalone staging service, set `SPRING_REGISTRATION_URL` to its HTTPS origin. In the Vercel preview, the private binding supplies `SPRING_BACKEND_URL`, and the Next.js token activates the integration.

The Next.js form and REST routes delegate registration, cancellation, and organizer capacity changes to the private Spring endpoint. They retain same-origin checks and request rate limiting. The database function locks the event, keeps cancelled registrations in history, promotes the oldest active waitlist entries, and commits the inbox notifications with the seat change. A missing, expired, or revoked session requires sign-in again.

Apply the [registration read grants](sql/registration-reads.sql) after the write grants. The same configuration then delegates event rosters, the administrator roster directory, and My Events data to Spring. The stored read checks the session and the applicable organizer or administrator permission in one database snapshot. The public roster endpoint retains its denial audit and JSON response.

To roll back the integration, remove `SPRING_REGISTRATION_URL` and `SPRING_REGISTRATION_SERVICE_TOKEN` from Next.js and redeploy. Existing registrations and cancellations remain readable with either path.

## Stage organizer draft management

Create a separate `terrapin_event` login with no role memberships and apply [the organizer draft grants](sql/event-management-grants.sql). Set `CEMS_EVENTS_ENABLED=true`, `CEMS_EVENTS_DB_URL`, and `CEMS_EVENTS_DB_PASSWORD` on Spring. Set a new 64-character lowercase hexadecimal secret as `CEMS_EVENTS_SERVICE_TOKEN` on Spring and `SPRING_EVENTS_SERVICE_TOKEN` on Next.js. The Vercel preview binding supplies `SPRING_BACKEND_URL`. Standalone staging uses `SPRING_EVENTS_URL` set to the Spring HTTPS origin.

Apply [the event read grants](sql/event-reads.sql) before enabling this feature. Spring serves event details, the organizer workspace, and the approval queue. Guests can read published details. Private views require a matching live session and the appropriate organizer or administrator role.

Apply [the venue grants](sql/venue-grants.sql) for the organizer's venue selector. It uses the same protected Spring connection and checks current organizer access. Draft creation and capacity updates validate the selected venue limit in PostgreSQL.

Spring accepts organizer draft creation, draft edits, and submission. The event transaction checks the live organizer session, ownership, venue capacity, and Eastern calendar times. The organizer account lock serializes submissions at the five-pending limit. The organizer workspace and approval queue continue to display the same stored state.

Remove `SPRING_EVENTS_URL` and `SPRING_EVENTS_SERVICE_TOKEN` and redeploy Next.js to use its organizer writes again.

## Stage notification inbox

Apply [the inbox grants](sql/notification-grants.sql) as the database owner after creating the `terrapin_notification` login. Set `CEMS_INBOX_ENABLED=true`, `CEMS_INBOX_DB_URL`, and `CEMS_INBOX_DB_PASSWORD` on Spring. Store a separate 64-character lowercase hexadecimal secret as `CEMS_INBOX_SERVICE_TOKEN` on Spring and `SPRING_INBOX_SERVICE_TOKEN` on Next.js. The Vercel preview binding supplies `SPRING_BACKEND_URL`. Standalone staging uses `SPRING_INBOX_URL`.

After confirming a seat or promoting a waitlisted attendee, sign in as that attendee and open Inbox. Spring returns the latest 100 messages for the active session's account. To roll back the integration, remove `SPRING_INBOX_URL` and `SPRING_INBOX_SERVICE_TOKEN` from Next.js and redeploy.

## Stage scheduled cleanup

Create the `terrapin_maintenance` runtime login and apply [the maintenance grants](sql/maintenance-grants.sql) as the database owner. Set `CEMS_MAINTENANCE_ENABLED=true`, `CEMS_MAINTENANCE_DB_URL`, and `CEMS_MAINTENANCE_DB_PASSWORD` on Spring. Set a new 64-character lowercase hexadecimal token as `CEMS_MAINTENANCE_SERVICE_TOKEN` on Spring and `SPRING_MAINTENANCE_SERVICE_TOKEN` on Next.js. Vercel supplies `SPRING_BACKEND_URL` when the preview manifest is used. Standalone staging uses `SPRING_MAINTENANCE_URL`.

The existing Next.js cron route still checks `CRON_SECRET`. Spring then removes up to 1,000 expired sessions and 1,000 stale rate-limit counters in one transaction, skipping active locks. The separate staging manifest leaves the recurring schedule off. Set a separate Preview `CRON_SECRET` to exercise the staging cron route over HTTPS with disposable rows. The Compose demo generates its own cron secret and supports `./scripts/compose-demo.sh cleanup`.

## Stage account administration

Create the `terrapin_account_admin` login and apply [the account administration grants](sql/account-administration-grants.sql). Set `CEMS_ACCOUNTS_ENABLED=true`, `CEMS_ACCOUNTS_DB_URL`, and `CEMS_ACCOUNTS_DB_PASSWORD` on Spring. Supply a separate 64-character lowercase hexadecimal token as `CEMS_ACCOUNTS_SERVICE_TOKEN` on Spring and `SPRING_ACCOUNTS_SERVICE_TOKEN` on Next.js. Vercel supplies `SPRING_BACKEND_URL`. Standalone staging uses `SPRING_ACCOUNTS_URL`.

The system administrator can view the account directory, update roles, and activate or deactivate accounts through Spring. Deactivation revokes existing sessions. The same database lock protects the last active system administrator during the migration. For rollback, remove the Next.js account service settings and redeploy.

## Stage authentication

Create the `terrapin_auth` login with no role memberships and apply [the authentication grants](sql/authentication-grants.sql) as the database owner. This credential can read an individual account's password hash and issue sessions through the authentication functions. Store it only with Spring's authentication service. Set `CEMS_AUTH_ENABLED=true`, `CEMS_AUTH_DB_URL`, and `CEMS_AUTH_DB_PASSWORD` in Spring. Set a separate 64-character lowercase hexadecimal token as `CEMS_AUTH_SERVICE_TOKEN` on Spring and `SPRING_AUTH_SERVICE_TOKEN` on Next.js. The preview binding provides `SPRING_BACKEND_URL`. Standalone staging uses `SPRING_AUTH_URL`.

Next.js rate-limits incoming authentication requests and sets the browser cookie. Spring verifies existing Argon2id and legacy scrypt passwords, upgrades legacy hashes on successful sign-in, and issues or revokes sessions in PostgreSQL. Set `SELF_SIGNUP_ENABLED` consistently on both services. To roll back, remove the Next.js authentication settings and redeploy. The credential hashes and session cookies work with either service.

## Stage request throttling

Apply the current [schema](../lib/schema.sql), then create the `terrapin_rate` login and apply [the rate limit grants](sql/rate-limit-grants.sql). Set `CEMS_RATE_ENABLED=true`, `CEMS_RATE_DB_URL`, and `CEMS_RATE_DB_PASSWORD` in Spring. Configure a distinct 64-character lowercase hexadecimal token as `CEMS_RATE_SERVICE_TOKEN` on Spring and `SPRING_RATE_SERVICE_TOKEN` on Next.js. The preview binding sets `SPRING_BACKEND_URL`. Standalone staging uses `SPRING_RATE_URL`.

Next.js selects the request scope and hashes the subject before calling Spring. Both runtimes use the same rolling counters and advisory locks. With the Spring integration enabled, a limiter outage stops the operation before authentication or registration. Schedule the existing cleanup route to remove stale counters outside the request path.

## Stage ingress audit recording

Create the `terrapin_audit` login and apply [the ingress audit grants](sql/audit-grants.sql). Set `CEMS_AUDIT_ENABLED=true`, `CEMS_AUDIT_DB_URL`, and `CEMS_AUDIT_DB_PASSWORD` in Spring. Configure a distinct 64-character lowercase hexadecimal token as `CEMS_AUDIT_SERVICE_TOKEN` on Spring and `SPRING_AUDIT_SERVICE_TOKEN` on Next.js. The preview binding provides `SPRING_BACKEND_URL`. Standalone staging uses `SPRING_AUDIT_URL`.

Spring records gateway denials, malformed sign-ins, and rate-limited requests. It attributes a request to an account only when the session matches and is still active. If the standalone audit service cannot persist an entry, Next.js logs the failure and preserves the denial. The existing service transactions continue to record their own audit entries atomically with data changes.

## Docker Compose demo

The local stack runs Next.js, two Spring Boot instances, PostgreSQL 16, and an Nginx HTTPS gateway. Next.js sends app requests through the private gateway to either Spring instance. Next.js has no database credentials and does not join the data network. Only Nginx binds to loopback host ports.

With Docker Desktop or Docker Engine and Compose running, use the repository root:

```sh
./scripts/compose-demo.sh up --build --wait
./scripts/compose-demo.sh login
./scripts/compose-demo.sh verify
```

Open [the local demo](https://localhost:8443). For a trusted browser connection, import the demo CA at `deploy/compose/.local/ca.crt` into a dedicated demo browser profile. The verification script uses that CA directly. Plain HTTP on port 8088 redirects to HTTPS.

Use the generated coordinator login to create a draft, submit it, and approve it. Then sign out and create a fictional student account to register for the event. The stack seeds four published sample events. The database volume retains local data on subsequent starts.

The verification script checks Spring readiness through Next.js and exercises registration's origin and anonymous-access checks through Nginx. It then stops one of the two Spring instances, checks that the other keeps serving requests, and verifies that both rejoin after restart.

Run `./scripts/compose-demo.sh down` to stop the stack and keep the data. Keep `deploy/compose/.local/` with its database volume. The first startup generates the passwords stored there and uses them to initialize the volume.

## Vercel Spring preview

Use a dedicated Vercel project with Deployment Protection and an isolated Neon staging database. Enable the Services framework in that project. The [preview configuration](../deploy/vercel/spring-preview.json) builds Next.js and the Spring Docker image and routes public requests to Next.js. The private binding injects `SPRING_BACKEND_URL` at runtime.

1. Apply [the app schema](../lib/schema.sql) and all the Spring grants listed in [Spring CI](../.github/workflows/spring-backend.yml) to the same staging database. Create the separate runtime logins described above. Use a direct owner connection for setup and seed fictional accounts on staging.
2. In the dedicated project's **Preview** environment, set `PORT=8080` and the Spring JDBC URLs, database role passwords, and feature settings listed above. Store database passwords, service tokens and the preview `CRON_SECRET` as encrypted variables. For Neon use a JDBC URL with `sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`.
3. Set both copies of each service token and match `SELF_SIGNUP_ENABLED` across services. The shared binding supplies the origin for the catalog and authenticated services. The full Spring configuration runs Next.js without `DATABASE_URL`.
4. Deploy a committed snapshot with the preview configuration. A fresh Vercel project needs an initial deployment before its Preview environment is available.

```sh
preview_dir=$(mktemp -d)
git archive HEAD | tar -xf - -C "$preview_dir"
cp "$preview_dir/deploy/vercel/spring-preview.json" "$preview_dir/vercel.json"
(cd "$preview_dir" && vercel deploy --project terrapin-spring-preview --environment preview)
```

Check `/api/health` for Spring readiness. Verify moderator and student sign-in, draft submission and approval, registration, waitlist promotion, account changes, and authenticated cleanup. A public request to a Spring internal path should return no service data.

### Production rollout

The [root production configuration](../vercel.json) deploys Next.js and Spring with private service routing and the existing daily cleanup schedule. The live Vercel project uses the registry-compatible name `cemsterrapinevents`. After the protected preview passes, apply the same grants to the existing production database and configure production-only runtime credentials.

Build a candidate with `vercel deploy --prod --skip-domain` from a committed snapshot. Run the workflow checks against the candidate, then use `vercel promote <deployment-id>`. Retain the previous deployment for rollback. The database schema, password hashes, and session cookies remain compatible. Git-based releases use the same root manifest. [Vercel staged deployments](https://vercel.com/docs/cli/deploying-from-cli#deploying-a-staged-production-build)

For the event timeout and approval notification release, deploy the updated Spring and Next.js code before updating production SQL. It handles both the existing outcomes and the new `EVENT_BUSY` result. Apply the current schema and reapply the approval, registration, and event-management SQL to the same database so the indexes, timeout, and approval notice take effect. To roll back to an earlier application build, first restore the previous three SQL function definitions. The indexes can remain.

## Verify

Create a fresh disposable PostgreSQL database with the schema and the runtime logins and grants above. Apply the test fixtures in the order shown in the [Spring CI workflow](../.github/workflows/spring-backend.yml). Create a second disposable database named `terrapin_maintenance_test` with the schema, maintenance login, and its grants. Give the cleanup test the JDBC URL of that database.

Run `./mvnw clean verify` from `backend` with the configured database connections and service credentials. The Java tests enable the protected routes for their test contexts. Set `CEMS_TEST_DB_OWNER_USER` and `CEMS_TEST_DB_OWNER_PASSWORD` to the disposable database owner so the tests can inspect and exercise database state. CI runs these checks on PostgreSQL 16.

JaCoCo enforces 80% aggregate Java source line coverage across the Maven test run, including PostgreSQL integration tests. A line is covered when the tests execute an instruction mapped to it. Branch coverage appears in the report. Open `target/site/jacoco/index.html` locally or download the `spring-coverage` artifact from GitHub Actions for the HTML and XML reports.

The Spring CI workflow runs Chromium against both services. The first test uses a separate Next.js database to verify that Explore gets its results from Spring. The full-stack browser run starts Next.js without a database connection and exercises Spring-backed login, approvals, registration, account access, roster APIs, and cleanup. The final check stops Spring and verifies the directory's outage message. Failed browser runs retain traces and the Spring process log for seven days. Node and browser fixtures require plain loopback database URLs.
