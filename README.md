# Terrapin Events

Terrapin Events is a University of Maryland course prototype for campus events. Students browse, register, join waitlists, and see updates in their inbox. Organizers submit events and manage rosters and capacity. Administrators review submissions and publish events.

[Live site](https://cemsterrapinevents.vercel.app) · [Demo guide](docs/live-demo.md) · [Traceability matrix](docs/prototype-verification.md#architecture-conformance) · [Documentation index](docs/README.md)

[Software Architecture Document (PDF)](docs/SAD.pdf) · [Software Architecture and Detailed Design (PDF)](docs/SADD.pdf)

## Repository map

In production, **Next.js on Vercel** renders the UI and routes requests to a **private Spring Boot container**, which connects to **Neon PostgreSQL**. Vercel also schedules daily cleanup. The local Docker Compose demo uses **Nginx** and two Spring instances to show failover.

| Where | What you’ll find |
| --- | --- |
| [app/](app/) | Next.js and React pages, form actions, and public API routes |
| [lib/](lib/) | Server adapters, local JavaScript backend, and [database schema](lib/schema.sql) |
| [backend/](backend/) | Java 21 and Spring Boot services, JDBC access, [SQL grants](backend/sql/), and Java tests |
| [vercel.json](vercel.json) and [compose.demo.yml](compose.demo.yml) | Production routing and local Docker topology |
| [tests/](tests/) and [.github/workflows/](.github/workflows/) | Node tests, Playwright browser tests, and CI |

[Dependencies, generated files, and managed services](docs/README.md#dependencies-and-generated-files) · [Spring setup and production rollout](backend/README.md#production-rollout)

## Run locally

For a production-like stack with its own sample data, follow the [Docker Compose demo](backend/README.md#docker-compose-demo).

For Next.js development, use **Node.js 22.13 or later in the 22.x series** and a local PostgreSQL database. If you need one, start PostgreSQL 16 with Docker.

```sh
docker run --name terrapin-postgres -d -p 127.0.0.1:5432:5432 \
  -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=terrapin postgres:16
```

From the repository root, install dependencies and create your local settings file.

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

Use the [Node and browser CI workflow](.github/workflows/tests.yml) and the [Spring test instructions](backend/README.md#verify) to prepare test databases. The [Spring CI workflow](.github/workflows/spring-backend.yml) also builds Next.js and exercises the full stack in Chromium without a direct Next.js database connection.

### Registration and roster API

Use a signed-in demo account’s `terrapin_session` cookie. Send the app’s exact `Origin` on writes.

| Endpoint | Access |
| --- | --- |
| `POST /api/events/{id}/registrations` | Attendee registers with an empty body. The response includes the registration ID and confirmed or waitlisted status. |
| `DELETE /api/registrations/{id}` | Attendee cancels their own registration before the event starts. |
| `GET /api/events/{id}/roster` | An organizer reads their own event roster. An administrator can read any event roster. |

[API acceptance tests](tests/browser/mvp-api.spec.js) · [Load results](docs/load-verification.md) · [Recovery evidence](docs/recovery-verification.md)
