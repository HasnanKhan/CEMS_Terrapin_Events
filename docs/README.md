# Documentation index

[Project README](../README.md) · [Live demo](live-demo.md) · [Traceability matrix](prototype-verification.md#architecture-conformance)

| Task | Start here |
| --- | --- |
| Rehearse the student and admin demo | [Live workflow](live-demo.md#live-workflow) |
| Trace a user action to code | [Feature map](#follow-a-feature-from-the-ui-to-spring) |
| Read the architecture and detailed design | [SAD (PDF)](SAD.pdf) · [SADD (PDF)](SADD.pdf) |
| Review requirements and gaps | [Traceability and verification](prototype-verification.md) |
| Run the local or hosted stack | [Backend setup](../backend/README.md) |
| Find measured results | [CI evidence](prototype-verification.md#test-plan-and-evidence) · [Load tests](load-verification.md) · [Recovery and security](recovery-verification.md) |

## Follow a feature from the UI to Spring

Read each row from left to right. Next.js pages and public API routes call server adapters. The adapters call Spring through a private binding. Spring reads and writes PostgreSQL through restricted views and functions. [Pages](../app/page.js) · [Public routes](../app/api/) · [Vercel binding](../vercel.json)

| Feature | Next.js entry point | Spring and database | Start with this test |
| --- | --- | --- | --- |
| Sign-up, sign-in, sessions, and account administration | [Auth service](../lib/auth.js) | [Identity package](../backend/src/main/java/edu/umd/cems/identity/) · [Authentication grants](../backend/sql/authentication-grants.sql) | [Authentication integration](../backend/src/test/java/edu/umd/cems/AuthenticationHttpTest.java) · [Account access browser test](../tests/browser/account-access.spec.js) |
| Explore and event details | [Page renderer](../app/page.js) · [Catalog adapter](../lib/spring-catalog.js) | [Catalog package](../backend/src/main/java/edu/umd/cems/catalog/) · [Event read functions](../backend/sql/event-reads.sql) | [Catalog browser test](../tests/browser/spring-catalog.spec.js) · [Event access integration](../backend/src/test/java/edu/umd/cems/EventReadHttpTest.java) |
| Draft, venue selection, submission, and approval | [Event service](../lib/event/service.js) | [Event package](../backend/src/main/java/edu/umd/cems/event/) · [Venue package](../backend/src/main/java/edu/umd/cems/venue/) · [Approval function](../backend/sql/approval-grants.sql) | [MVP browser workflow](../tests/browser/mvp.spec.js) |
| Registration, waitlist, cancellation, and roster | [Registration service](../lib/registration/service.js) · [Public REST contract](../README.md#registration-and-roster-api) | [Registration package](../backend/src/main/java/edu/umd/cems/registration/) · [Seat transaction](../backend/sql/registration-grants.sql) | [API workflows](../tests/browser/mvp-api.spec.js) · [Registration integration](../backend/src/test/java/edu/umd/cems/RegistrationHttpTest.java) |
| Inbox and notices | [Inbox service](../lib/notification/service.js) · [In-app adapter](../lib/notification/channel.js) | [Spring Inbox](../backend/src/main/java/edu/umd/cems/notification/) · [Delivery function](../lib/schema.sql) | [Inbox integration](../backend/src/test/java/edu/umd/cems/InboxHttpTest.java) · [Channel test](../tests/notification-channel.test.js) |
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
