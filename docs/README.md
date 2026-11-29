# Repository guide

[Project README](../README.md) · [Live demo](live-demo.md) · [Conformance matrix](prototype-verification.md#architecture-conformance)

## Follow a feature from the UI to Spring

The [Next.js pages](../app/page.js) render the app and the [server actions](../app/actions.js) handle form submissions. The [public API routes](../app/api/) share the same server-side service adapters under [`lib/`](../lib/). In production those adapters call Spring over the private binding in [`vercel.json`](../vercel.json). Spring services query PostgreSQL through restricted views and functions.

| Feature | Next.js entry point | Spring and database | Start with this test |
| --- | --- | --- | --- |
| Sign-up, sign-in, sessions, and account administration | [Auth service](../lib/auth.js) | [Identity package](../backend/src/main/java/edu/umd/cems/identity/) · [Authentication grants](../backend/sql/authentication-grants.sql) | [Authentication integration](../backend/src/test/java/edu/umd/cems/AuthenticationHttpTest.java) · [Account access browser test](../tests/browser/account-access.spec.js) |
| Explore and event details | [Page renderer](../app/page.js) · [Catalog adapter](../lib/spring-catalog.js) | [Catalog package](../backend/src/main/java/edu/umd/cems/catalog/) · [Event read functions](../backend/sql/event-reads.sql) | [Catalog browser test](../tests/browser/spring-catalog.spec.js) · [Event access integration](../backend/src/test/java/edu/umd/cems/EventReadHttpTest.java) |
| Draft, venue selection, submission, and approval | [Event service](../lib/event/service.js) | [Event package](../backend/src/main/java/edu/umd/cems/event/) · [Venue package](../backend/src/main/java/edu/umd/cems/venue/) · [Approval function](../backend/sql/approval-grants.sql) | [MVP browser workflow](../tests/browser/mvp.spec.js) |
| Registration, waitlist, cancellation, and roster | [Registration service](../lib/registration/service.js) · [Public REST contract](../README.md#registration-and-roster-api) | [Registration package](../backend/src/main/java/edu/umd/cems/registration/) · [Seat transaction](../backend/sql/registration-grants.sql) | [API workflows](../tests/browser/mvp-api.spec.js) · [Registration integration](../backend/src/test/java/edu/umd/cems/RegistrationHttpTest.java) |
| Inbox | [Inbox service](../lib/notification/service.js) | [Notification package](../backend/src/main/java/edu/umd/cems/notification/) · [Inbox read function](../backend/sql/notification-grants.sql) | [Inbox integration](../backend/src/test/java/edu/umd/cems/InboxHttpTest.java) |
| Audit, rate limits, and cleanup | [Audit adapter](../lib/spring-audit.js) · [Rate limit adapter](../lib/rate-limit.js) · [Cron route](../app/api/cron/cleanup/route.js) | [Audit package](../backend/src/main/java/edu/umd/cems/audit/) · [Rate limit package](../backend/src/main/java/edu/umd/cems/ratelimit/) · [Maintenance package](../backend/src/main/java/edu/umd/cems/maintenance/) | [Audit integration](../backend/src/test/java/edu/umd/cems/IngressAuditHttpTest.java) · [Full-stack readiness and cleanup](../tests/browser/spring-deployment.spec.js) |

## Setup and evidence

| Task | Reference |
| --- | --- |
| Run the app or find environment variable names | [Local setup](../README.md#run-locally) · [Example environment](../.env.example) |
| Run the local two-instance demo | [Docker Compose instructions](../backend/README.md#docker-compose-demo) · [Nginx routing](../deploy/compose/nginx.conf) |
| Find the schema, Spring credentials configuration, and deployment steps | [PostgreSQL schema](../lib/schema.sql) · [Spring configuration](../backend/src/main/resources/application.properties) · [Production rollout](../backend/README.md#production-rollout) |
| Find requirements coverage and deviations | [Functional requirements](prototype-verification.md#functional-requirements) · [Quality attributes](prototype-verification.md#nonfunctional-requirements) · [Architecture conformance](prototype-verification.md#architecture-conformance) |
| Find test commands and recorded results | [Test commands](../README.md#prototype-verification) · [Load verification](load-verification.md) · [Recovery verification](recovery-verification.md) |

## Dependencies and generated files

- The team maintains the application code, SQL, deployment manifests, and tests. [`package.json`](../package.json) and [`pom.xml`](../backend/pom.xml) declare the third-party dependencies. Vercel operates production ingress, container execution, and scheduling. Neon operates PostgreSQL.
- npm generates [`package-lock.json`](../package-lock.json), and Maven provides the checked-in [wrapper scripts](../backend/mvnw). Builds and tests generate `.next/`, `backend/target/`, and coverage and browser reports. Repository ignore rules keep those outputs and local settings out of Git. [Root ignore rules](../.gitignore) · [Backend ignore rules](../backend/.gitignore)
- AI-assisted development supported implementation, testing, and documentation. The project team is responsible for explaining design decisions, verifying the implementation, and submitting the final work.
