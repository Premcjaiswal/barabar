# Barabar

Shared expenses, kept even. A web app for groups ("circles") to record shared costs and see who owes whom.

**Status:** Phase 8 (account page, account deletion, legal pages and the landing page) of 9 complete. Hardening and the public deployment are still to come. See [docs/DEVELOPMENT_ROADMAP.md](docs/DEVELOPMENT_ROADMAP.md) for progress.

## What you need

| Tool | Version | Notes |
|---|---|---|
| Java | 21 | |
| Maven | 3.9+ | |
| Node.js | 22 or 24 (LTS) | Odd-numbered releases such as 23 work but are not supported by the newest test tooling |
| MySQL | 8.0.16+ | Through Docker (recommended) or installed locally |
| Docker | optional | Runs MySQL and the mail catcher, and is needed for the database integration tests |

## Run it locally

### 1. Start the database

With Docker:

```
docker compose up -d
```

Or with your own MySQL 8, once:

```
mysql -u root -p < scripts/create-local-database.sql
```

Both give you a database `barabar` with the login `barabar` / `barabar` on `localhost:3306`. To use different settings, set `DB_URL`, `DB_USER` and `DB_PASSWORD` before starting the backend.

### 2. Start the backend

```
cd backend
mvn spring-boot:run
```

It listens on http://localhost:8080. Health check: http://localhost:8080/actuator/health. API documentation (development only): http://localhost:8080/swagger-ui.html

Verification and password-reset emails go to Mailpit (http://localhost:8025) when Docker Compose is running. Without Mailpit, start the backend with `MAIL_MODE=log` and the emails, with their links, are printed in the backend's console instead:

```
MAIL_MODE=log mvn spring-boot:run
```

Requests are rate limited per network address. By default the backend counts each request against the address that connected to it and ignores the `X-Forwarded-For` header, which is right for local development. Behind a reverse proxy, set `TRUSTED_PROXIES` to the proxy's address or range so that visitors are counted individually; see docs/ARCHITECTURE.md section 6.5.

Google sign-in is optional. Leave `GOOGLE_CLIENT_ID` unset and everything works with email and password; set it to a Google OAuth client id to switch the Google button on.

### 3. Start the frontend

```
cd frontend
npm install
npm run dev
```

Open http://localhost:5173 and log in. Vite forwards `/api` and `/actuator/health` to the backend, so the browser only ever talks to one origin.

### Sample data

Started with an empty database, the backend (under its default `dev` profile) fills in sample data so there is something to look at straight away: two circles, people who have and have not joined, expenses of every split type, one settlement and two repeating expenses. Three accounts can log in, all with the development password `barabar-demo-2026`:

| Email | Who |
|---|---|
| `asha@barabar.localhost` | Admin of "Goa 2026", member of "Flat 4B" |
| `rohit@barabar.localhost` | Admin of "Flat 4B", member of "Goa 2026" |
| `meera@barabar.localhost` | Member of "Goa 2026" |

These accounts exist only in a local development database: the seed never runs under the production profile, and never into a database that already has users. To start empty instead, set `SEED_DEMO_DATA=false`.

In development there is also a component gallery at http://localhost:5173/dev/components. It is left out of production builds.

## Tests and checks

| Command | Where | What it does |
|---|---|---|
| `mvn verify` | `backend/` | Unit and integration tests. The integration tests need MySQL: they start one with Docker, or use the database named by `TEST_DB_URL`. With neither they are reported as skipped (on a CI machine, where `CI=true`, they fail instead, so a green build never means the database tests did not run). |
| `npm test` | `frontend/` | Unit and component tests, including the colour-contrast check on the design tokens |
| `npm run lint` | `frontend/` | Lint |
| `npm run typecheck` | `frontend/` | TypeScript |
| `npm run build` | `frontend/` | Production build into `frontend/dist` |
| `npm run e2e` | `frontend/` | The end-to-end core journey in a real browser. Needs the backend running; see below |

To run the integration tests without Docker, create an empty schema and point the tests at it. They delete all rows between tests, so never use a database you care about:

```
TEST_DB_URL="jdbc:mysql://localhost:3306/barabar_test?connectionTimeZone=UTC" TEST_DB_USER=barabar TEST_DB_PASSWORD=barabar mvn verify
```

CI (`.github/workflows/ci.yml`) runs the unit, integration and build steps on every push, with Docker, so the database tests always run there. It does not run the end-to-end test yet.

### End-to-end test

`frontend/e2e/core-journey.spec.ts` walks the whole core application in a browser: sign-up with email verification and password reset, circles, people who have not joined yet, every split type, balances, settling up, activity and search. It uses the Edge or Chrome already installed (set `E2E_BROWSER=chrome` for Chrome), so nothing is downloaded.

1. Start the backend with emails written to its log, and send that log to a file:
   ```
   MAIL_MODE=log mvn spring-boot:run > backend.log 2>&1
   ```
2. In `frontend/`, tell the test where the log is and run it (it starts the web app itself if it is not running):
   ```
   E2E_BACKEND_LOG=../backend/backend.log npm run e2e
   ```

`frontend/e2e/insights-export-recurring.spec.ts` covers insights, the CSV download and repeating expenses. Set `E2E_SCREENSHOTS` to a folder to have it save a screenshot of each screen there.

`frontend/e2e/account-landing.spec.ts` covers the landing page and its example, the legal pages, the Account page and deleting an account. It registers two new accounts on each run and takes screenshots in the same way.

`frontend/e2e/accessibility.spec.ts` is run by the same command. It scans every page and dialog for accessibility rule violations and checks keyboard use, focus and form errors. Both of these log in as a sample account, so they need the sample data described above.

Each run of the journey creates fresh accounts, so it can be repeated against the same database. The server allows twenty sign-ups an hour from one address and each run makes two; if a run is refused for that reason, restart the backend (the counts are kept in memory).

## Layout

```
docs/        planning documents: plan, architecture, schema, API, UI, roadmap
backend/     Spring Boot application (Java 21, Maven)
frontend/    React + Vite + TypeScript application (end-to-end tests in frontend/e2e)
scripts/     helper scripts
```

Conventions worth knowing before changing code:

- **Money is integer paise everywhere.** `frontend/src/lib/money.ts` is the only place text and paise are converted.
- **Shares are computed by the split engine, on the server.** `backend/.../split/SplitEngine.java` is the authority; `frontend/src/lib/split.ts` mirrors it for live previews. Both must pass the shared vectors in `backend/src/test/resources/vectors/split-vectors.json`: change the rules in one and the other's tests fail.
- **A balance is never stored.** `backend/.../member/MemberLedger.java` computes net balances from the ledger on every request, and is the only place that does. `backend/.../balance/Debts.java` turns them into "who pays whom" and has no database in it, so it can be tested exhaustively.
- **Repeating expenses are created by a daily job** (`backend/.../recurring/RecurringJob.java`, 00:30 Indian time and at start-up). It is safe to run any number of times: it takes the circle's lock like every other ledger change, and a unique key stops an occurrence being created twice.
- **Every API error is `application/problem+json`** with a stable `code`, produced by `GlobalExceptionHandler`.
- **Design tokens live in `frontend/src/styles/index.css`.** A test fails if a text colour pair drops below WCAG AA.
- **No dead controls.** A navigation item or button is added in the phase that builds what it does.
