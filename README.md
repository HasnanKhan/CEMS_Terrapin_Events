# Terrapin Events

Terrapin Events is a campus event management prototype built for ENPM 613 at the University of Maryland. Organizers draft and submit events, event administrators approve and publish them, and students register or join a waitlist. Students see confirmations and promotions in their inbox.

**AI-assisted development.** The team used AI tools to help implement the prototype, write tests, and prepare documentation. The team made the architecture decisions and reviewed and verified the submitted work.

## Architecture

In production, the browser reaches **Next.js on Vercel**. Next.js calls a **private Spring Boot container**, which reads and writes **Neon PostgreSQL** using restricted database roles. Vercel handles public HTTPS, service routing, and scheduled cleanup.

The frontend uses **Next.js 16, React 19, and Node.js 22**. The backend uses **Spring Boot 3, Java 21, Spring Security, and JDBC**. The complete dependency lists are in [package.json](package.json) and [backend/pom.xml](backend/pom.xml).

The local Docker Compose demo uses **Nginx** and two Spring instances to demonstrate failover.

## Repository map

| Where | What you’ll find |
| --- | --- |
| [app/](app/) | React pages, server actions, and public API routes |
| [lib/](lib/) | Next.js-to-Spring adapters, local JavaScript backend, and [PostgreSQL schema](lib/schema.sql) |
| [backend/](backend/) | Spring services, Java tests, and [database grants](backend/sql/) |
| [tests/](tests/) and [.github/workflows/](.github/workflows/) | Node and Playwright tests, plus CI for the frontend and backend |
| [vercel.json](vercel.json) and [compose.demo.yml](compose.demo.yml) | Hosted service configuration and local Docker topology |
| [docs/](docs/) | Architecture documents, traceability matrix, and verification evidence |

## Submission documents

- [Software Architecture Document (SAD)](docs/SAD.pdf)
- [Software Architecture and Detailed Design (SADD)](docs/SADD.pdf)
- The traceability matrix is in `docs/prototype-verification.md`.

See the [dependency and provenance notes](docs/README.md#dependencies-and-generated-files) for generated files, managed services, and AI-assisted development.

## Run locally

### Full-stack demo

With Docker running, start the local stack and display the fictional demo credentials.

```sh
./scripts/compose-demo.sh up --build --wait
./scripts/compose-demo.sh login
```

Open [localhost:8443](https://localhost:8443). The [Docker Compose instructions](backend/README.md#docker-compose-demo) cover trusting the local certificate and checking failover.

### Next.js development

For Next.js development, use **Node.js 22.13 or later in the 22.x series** and a local PostgreSQL database. If you need one, start PostgreSQL 16 with Docker.

```sh
docker run --name terrapin-postgres -d -p 127.0.0.1:5432:5432 \
  -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=terrapin postgres:16
```

From the repository root, install dependencies and copy the example settings.

```sh
npm ci
test -f .env.local || cp .env.example .env.local
```

Set `DATABASE_URL` in `.env.local` to your local database and leave `DATABASE_URL_UNPOOLED` blank. The example already matches the Docker command. For a demo coordinator, set `BOOTSTRAP_EMAIL` to a fictional `@umd.edu` address and `BOOTSTRAP_PASSWORD` to a unique password of 12–128 characters with a letter and a number. Set `SEED_DEMO=true` before the first setup to add four sample events.

```sh
npm run db:setup
npm run dev
```

Open [localhost:3000](http://localhost:3000). Keep local settings and demo credentials out of Git. See [.env.example](.env.example) for the available settings.

## Prototype verification

| Command | What it checks |
| --- | --- |
| `npm test` | Node tests, including PostgreSQL cases when a disposable `TEST_DATABASE_URL` is configured |
| `npm run test:architecture` | Next.js dependency rules |
| `npm run test:coverage` | Statement coverage for the server libraries |
| `npm run test:browser` | Chromium workflows and accessibility checks with an isolated PostgreSQL fixture |
| `./mvnw clean verify` from `backend/` | Spring Boot and PostgreSQL integration tests with an 80% Java line coverage requirement |

See the [Spring test setup](backend/README.md#verify) for database fixtures. The [Node and browser workflow](.github/workflows/tests.yml) and [Spring workflow](.github/workflows/spring-backend.yml) run these checks in CI. Spring CI also runs Next.js with its direct database connection disabled to verify the full request path.

## Registration and roster API

Use a signed-in demo account’s `terrapin_session` cookie. Send the app’s exact `Origin` on writes.

| Endpoint | Access |
| --- | --- |
| `POST /api/events/{id}/registrations` | Attendee registers with an empty body. The response includes the registration ID and confirmed or waitlisted status. |
| `DELETE /api/registrations/{id}` | Attendee cancels their own registration before the event starts. |
| `GET /api/events/{id}/roster` | An organizer reads their own event roster. An administrator can read any event roster. |

[API acceptance tests](tests/browser/mvp-api.spec.js) · [Load results](docs/load-verification.md) · [Recovery evidence](docs/recovery-verification.md)
