# Controlled load verification

In the **latest recorded retest**, hosted browse, search, and detail met their p95 targets. Registration was **2,618 ms** against a **2,000 ms** target. Both 100-user runs preserved seat counts and FIFO promotion. The hosted retest ran on protected Preview before the Spring production cutover.

[Latest retest](#november-28-2026-retest) · [Repeat the run](#repeat-the-run) · [Measurement scope](#measurement-scope) · [Earlier local results](#results)

The harness covers SRS NFR-1 and NFR-2 server response times and NFR-4 and NFR-5 registration integrity. It launches a production build on IPv4 loopback and accepts only a local PostgreSQL database named `terrapin_load_test`. Each run creates synthetic accounts and a published event with 20 seats at the default load. The app receives ordinary same-origin requests and uses its normal database connection and registration code. Fixture rows are removed after each run.

## Results

Four runs on November 19, 2026 used 100 virtual users per run, Node.js 22.12.0, PostgreSQL 18.7, and the restricted application database login. Runs 1 through 3 used the registration experience candidate. Run 4 used the production build of commit `1a8d68f`, including the reviewed keyboard and focus fixes. The application, database, and load generator ran on the same Apple Silicon computer.

| Run | Browse p95 | Search p95 | Event detail p95 | Registration or waitlist p95 | Slowest submission |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 272 ms | 193 ms | 167 ms | 462 ms | 471 ms |
| 2 | 231 ms | 153 ms | 131 ms | 368 ms | 377 ms |
| 3 | 260 ms | 181 ms | 138 ms | 350 ms | 360 ms |
| 4 | 223 ms | 150 ms | 129 ms | 349 ms | 357 ms |
| SRS p95 target | ≤3,000 ms | ≤3,000 ms | ≤3,000 ms | ≤2,000 ms | |

Every run produced 20 confirmed and 80 waitlisted registrations. Every simulated attendee had one registration and a matching inbox entry. Each of three cancellations promoted the next attendee in registration order and wrote their promotion to the inbox. All runs completed with zero overbookings, duplicate registrations, or lost registrations.

## Repeat the run

Use a disposable local PostgreSQL instance. If you have Docker, this example starts one using the same major version as the repository CI suite.

```sh
docker run --rm --name terrapin-load-test-db -d -p 127.0.0.1:55445:5432 \
  -e POSTGRES_PASSWORD=load_test_only -e POSTGRES_DB=terrapin_load_test postgres:16
npm ci
npx playwright install chromium
npm run build
export LOAD_TEST_DATABASE_URL='postgresql://postgres:load_test_only@127.0.0.1:55445/terrapin_load_test'
node scripts/load-test.mjs
```

Run the script again to repeat the measurement. `LOAD_TEST_USERS` accepts 2 to 100 and defaults to 100. `LOAD_TEST_PORT` defaults to 3118. `LOAD_TEST_CHROMIUM_PATH` can point to an installed Chromium executable. The script exits with a nonzero status if a request or integrity check fails or a p95 target is missed.

For a repeat with the restricted runtime role, apply the schema with the test owner and provision the credentials on that same disposable database. The fixture work continues to use the owner connection.

```sh
psql "$LOAD_TEST_DATABASE_URL" -v ON_ERROR_STOP=1 -f lib/schema.sql
DATABASE_URL="$LOAD_TEST_DATABASE_URL" DATABASE_URL_UNPOOLED="$LOAD_TEST_DATABASE_URL" npm run db:provision-runtime
LOAD_TEST_RUNTIME_DATABASE_URL="$(env -u DATABASE_URL node --env-file=.env.runtime.local -p 'process.env.DATABASE_URL')" \
  node scripts/load-test.mjs
```

`db:provision-runtime` creates `.env.runtime.local` and requires that the file and role are both absent. Use a fresh checkout and local database instance if those names are in use. Stop the disposable container with `docker stop terrapin-load-test-db` after recording the results.

## Measurement scope

Each read phase warms its route, then issues 100 concurrent requests before proceeding to the next phase. The script measures full HTTP response bodies and uses the nearest-rank p95. The registration phase preloads the authenticated forms and then measures 100 concurrent submissions for one event, including the redirect and resulting HTML response. Chromium parses the rendered form fields before timing starts. Login, browser rendering and hydration, asset downloads, geographic latency, cold starts, and sustained traffic remain outside this measurement. Hosted Vercel and Neon performance requires a separate nonproduction run.

## Hosted Preview

A protected Vercel Preview of commit `463cc4b` ran on November 22, 2026 against the isolated Neon `pr-preview` branch. A unique fictional event confirmed the database boundary. The runs used temporary test access, synthetic accounts, and the app's restricted runtime login. Warmed browse, search, and detail measured full HTTP responses. Registration measured the ordinary form submission, redirect, and resulting response.

| Users | Browse p95 | Search p95 | Detail p95 | Registration p95 | Registration max |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 10 | 1,033 ms | 430 ms | 278 ms | 1,060 ms | 1,060 ms |
| 100 | 814 ms | 596 ms | 566 ms | 2,207 ms | 2,863 ms |
| SRS target | ≤3,000 ms | ≤3,000 ms | ≤3,000 ms | ≤2,000 ms | |

The 100-user burst produced 20 confirmed seats and 80 waitlist places with zero duplicate or lost registrations and three FIFO promotions. The 10-user run produced five confirmed seats and five waitlist places with the same integrity result. An earlier attempt stopped when Vercel redirected some concurrent requests. The recorded runs removed the synthetic load fixtures and revoked the temporary access. The larger registration burst missed the p95 target by 207 ms. Sustained load and browser-rendered latency remain open.

### November 28, 2026 retest

The released application code from `4aabc92` was tested on loopback and on a protected Vercel Preview with its own Neon database. Each path received a warmed 100-request burst. Registration included the usual form submission, redirect, and full response body. An initial Preview attempt redirected seven concurrent reads to deployment protection. The completed retest used an authenticated Preview session. Synthetic fixtures and test access were removed after the runs.

| Environment | Browse p95 | Search p95 | Detail p95 | Registration p95 | Registration max |
| --- | ---: | ---: | ---: | ---: | ---: |
| Loopback PostgreSQL | 269 ms | 167 ms | 155 ms | 428 ms | 443 ms |
| Protected Vercel Preview and Neon | 2,352 ms | 518 ms | 476 ms | 2,618 ms | 2,779 ms |
| SRS target | ≤3,000 ms | ≤3,000 ms | ≤3,000 ms | ≤2,000 ms | |

Both runs produced 20 confirmations, 80 waitlist entries, zero overbookings or duplicate or lost registrations, and three FIFO promotions. Hosted browse, search, and detail met their p95 targets. Hosted registration missed the target by 618 ms. The full sustained, two-instance protocol and browser-rendered latency remain open.
