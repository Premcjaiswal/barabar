# Architecture

## 1. System overview

```
Browser (React SPA)
   |  HTTPS, JSON, /api/v1
   v
Nginx  ── serves the built SPA, proxies /api to the backend (same origin)
   |
Spring Boot application (stateless)
   |── Spring Security filter chain (JWT)
   |── REST controllers  ->  services  ->  repositories (JPA)
   |── Scheduled jobs (recurring expenses, purges)
   |── Mail sender (SMTP)
   v
MySQL 8 (InnoDB, utf8mb4, Flyway-managed schema)
```

A single deployable backend (a modular monolith). Microservices would add cost with no benefit at this size.

## 2. Stack evaluation

Your preferred stack is sound and is kept without changes. The table lists it, then the additions.

| Layer | Choice | Verdict |
|---|---|---|
| Frontend | React + Vite | Keep |
| Backend | Java 21 + Spring Boot | Keep. Use the current stable Spring Boot release from start.spring.io when the project is generated. |
| Database | MySQL 8 | Keep. Requires 8.0.16 or later so CHECK constraints are enforced. |
| Auth | Spring Security + JWT | Keep, with a refresh-token design (section 6) |
| Persistence | Spring Data JPA | Keep |
| API style | REST | Keep |
| Build | Maven | Keep |

### Additions, each with its reason

| Addition | Why |
|---|---|
| TypeScript on the frontend | Money and split payloads are easy to get wrong; types catch that at build time |
| Flyway | Versioned, repeatable schema changes. `ddl-auto` is set to `validate`, never `update` |
| TanStack Query | Server-state caching, loading and error states, and cache invalidation after writes |
| React Router | Client-side routes and route guards |
| React Hook Form + Zod | Form state and validation that mirrors the server rules |
| Tailwind CSS with our own design tokens | Fast, consistent styling. All colours, fonts and radii come from our token file, so the look is ours, not a default theme |
| Radix UI primitives (dialog, popover, tabs) | Accessible focus handling and keyboard behaviour without imposing a visual style |
| springdoc-openapi | Generates browsable API docs from the controllers |
| Bucket4j | In-memory rate limiting on auth endpoints |
| Testcontainers (MySQL) | Integration tests run against real MySQL, not H2, so constraints and locking behave as in production |
| Vitest, React Testing Library, Playwright | Unit, component and end-to-end tests on the frontend |
| Docker Compose | One command to start MySQL, mail catcher, backend and frontend |
| GitHub Actions | Build and test on every push |

### Considered and rejected

| Option | Why not |
|---|---|
| Redux | TanStack Query covers server state; the little client state left fits in React context |
| Lombok | Java 21 records cover DTOs; entities are few and explicit code is easier to explain |
| MapStruct | Mapping is small enough to write by hand |
| Redis | No caching or shared session need at this scale |
| WebSockets for live updates | Refetch on focus and after writes is enough |
| H2 for tests | Behaves differently from MySQL on locking, JSON and CHECK constraints |

## 3. Repository layout

```
barabar/
  docs/                         planning documents (these files)
  backend/
    pom.xml
    src/main/java/com/barabar/
      BarabarApplication.java
      common/                   errors, problem responses, paging, clock, ids
      config/                   security, CORS, OpenAPI, scheduling, mail
      security/                 JWT service, auth filter, current-user resolver, rate limiter
      auth/                     register, login, Google, refresh, verify, reset
      user/                     profile, password change, account deletion
      circle/                   circles and settings
      member/                   members, roles, leave and remove
      invitation/               invite links and claiming
      expense/                  expenses and splits (controller, service, repository)
      split/                    pure split engine (no Spring, no JPA)
      balance/                  pure balance and simplification logic + query service
      settlement/
      recurring/                templates and the scheduled job
      activity/
      overview/                 dashboard aggregate
      insight/
      export/                   CSV
    src/main/resources/
      application.yml, application-dev.yml, application-prod.yml
      db/migration/             V1__init.sql, V2__...
    src/test/java/...           mirrors main
    src/test/resources/vectors/ shared split and balance test vectors (JSON)
  frontend/
    package.json, vite.config.ts, vitest.config.ts
    src/
      main.tsx
      app/                      shell, navigation, routes, system pages
      styles/                   index.css (Tailwind 4 design tokens and base styles)
      lib/                      api client, money, dates, split engine (TS mirror), query keys
      components/               design-system components (Button, Dialog, Field, ...)
      features/
        landing/ auth/ overview/ circles/ members/ expenses/
        balances/ settlements/ activity/ insights/ recurring/ account/ legal/
      test/                     setup, MSW handlers, shared vectors loader
    e2e/                        Playwright specs
  docker-compose.yml
  .github/workflows/ci.yml
```

Each backend feature package holds its controller, service, repository, entity and DTO records. Packages depend on `common` and `security`, and on other features only through their service interfaces.

## 4. Backend conventions

- **Layers:** controller (HTTP, validation) -> service (transactions, authorisation, rules) -> repository (JPA).
- **DTOs:** Java records with Bean Validation annotations. Entities never leave the service layer.
- **Transactions:** `@Transactional` on service methods. Read methods use `readOnly = true`.
- **Time:** an injected `Clock`. Timestamps are stored in UTC. Expense dates are plain calendar dates. The business zone for "today" and scheduled jobs is `Asia/Kolkata`.
- **Errors:** one `@RestControllerAdvice` maps exceptions to RFC 7807 problem responses with a stable `code` (see the API specification).
- **Authorisation:** a single `CircleAccess` component loads the caller's membership for a circle and throws `NotFound` when there is none. Every circle-scoped service method starts with it.
- **Open Session in View** is disabled; services return fully populated DTOs.

## 5. Core business logic

All money is a `long` count of paise. The split and balance code lives in `split/` and `balance/` as pure functions with no framework dependencies, so it can be unit-tested exhaustively. The frontend carries a TypeScript mirror of the split engine for live previews and the landing demo, and a small port of the net-balance formula and of debt simplification (`lib/debts.ts`) for the landing demo alone. Both sides run the same JSON test vectors: `split-vectors.json` for splits, and `debt-vectors.json` for balances and simplified payments, which the backend runs through its real API against MySQL. The debt vectors include every state the landing demo can be in. Their expected values come from a third, independent implementation (`scripts/make-debt-vectors.py`).

### 5.1 Limits

| Item | Limit |
|---|---|
| Expense amount | 1 paisa to 10,000,000,000 paise (₹10 crore) |
| Members per circle | 50 |
| Participants per expense | 1 to 50, all active members of the circle |
| Percent precision | 2 decimals, stored as basis points (10000 = 100%) |
| Share weight precision | 2 decimals, stored as hundredths (150 = 1.5 shares), each weight 1 to 1,000,000 |

With these limits `amount × weight` stays far below the `long` range. Multiplication still uses `Math.multiplyExact`.

### 5.2 Largest-remainder allocation

One routine underlies equal, percent and shares splits.

```
allocate(amount, weights[1..n], memberIds[1..n]):
    require amount > 0, n >= 1, every weight >= 0, W = sum(weights) > 0
    for i in 1..n:
        product   = amount * weights[i]
        base[i]   = product / W          # integer division, rounds down
        frac[i]   = product % W          # remainder, compared without floats
    leftover = amount - sum(base)        # 0 <= leftover < n
    order = indices sorted by frac descending, then memberId ascending
    for the first `leftover` indices in order:
        base[i] += 1
    return base                          # sum(base) == amount, always
```

Properties tested: shares sum to the amount; every share is within one paisa of its exact value; the result does not depend on input order; a zero weight yields a zero share.

### 5.3 Split types

| Type | Input per participant | Validation | Computation |
|---|---|---|---|
| Equal | none | at least one participant | `allocate(amount, [1,1,...])` |
| Exact | paise | each >= 0, sum equals amount | shares are the inputs |
| Percent | basis points | each >= 0, sum equals 10000 | `allocate(amount, basisPoints)` |
| Shares | weight in hundredths | each >= 1 | `allocate(amount, weights)` |

Participants with a zero share (possible in exact and percent) are dropped before saving. The original input is stored in `split_value` so the edit form shows what the user typed.

Examples:

| Case | Result (paise) |
|---|---|
| ₹100.00 equal among 3 (member ids 4, 7, 9) | 3334, 3333, 3333 |
| ₹100.01 at 50% / 30% / 20% | exact 5000.5, 3000.3, 2000.2 -> 5001, 3000, 2000 |
| ₹100.00 by shares 2 : 1 : 1 | 5000, 2500, 2500 |
| ₹0.02 equal among 3 | 1, 1, 0 (the zero share is dropped) |

### 5.4 Net balances

For each member `m` of a circle, over non-deleted rows:

```
net[m] =   sum(expense.amount   where expense.paidBy == m)
         - sum(split.share      where split.member  == m)
         + sum(settlement.amount where settlement.from == m)
         - sum(settlement.amount where settlement.to   == m)
```

Positive means the circle owes the member; negative means the member owes. Invariant: the sum of all `net` values is zero. Balances are computed on read with four grouped SQL sums per circle; nothing is stored.

### 5.5 Pairwise balances (simplify debts off)

```
owes[a][b] = sum over expenses paid by b of a's share   (a != b)
           - sum of settlements from a to b
pair(a, b) = owes[a][b] - owes[b][a]
if pair(a, b) > 0: a owes b that amount
```

A settlement recorded between two people with no direct debt shows up here as a reverse debt. That is expected, and the net balances in 5.4 are identical in both modes.

### 5.6 Debt simplification (simplify debts on)

Greedy matching of the largest creditor with the largest debtor.

```
simplify(net):                           # net: memberId -> paise, sums to 0
    creditors = max-heap of (amount, memberId) where net > 0
    debtors   = max-heap of (amount, memberId) where net < 0, amount = -net
    payments  = []
    while creditors and debtors are not empty:
        c = creditors.pop();  d = debtors.pop()
        pay = min(c.amount, d.amount)
        payments.add(from = d.memberId, to = c.memberId, amount = pay)
        if c.amount > pay: creditors.push(c.amount - pay, c.memberId)
        if d.amount > pay: debtors.push(d.amount - pay, d.memberId)
    return payments
```

Ties are broken by lower member id so the output is deterministic. Each step zeroes at least one person, so there are at most `n − 1` payments and the run time is `O(n log n)`.

Example: A +5000, B +1000, C −3500, D −2500
1. C pays A 3500 (A now +1500)
2. D pays A 1500 (D now −1000)
3. D pays B 1000

Note for the report: finding the true minimum number of payments is NP-hard (it reduces to subset sum). The greedy method is the standard practical answer and is what we implement.

### 5.7 Settlements

A settlement is a row `(from, to, amount, date)`. It changes balances through 5.4 and moves no money. Rules: `from != to`, both are members of the circle (active or departed), amount > 0. Paying more than is owed is allowed and simply reverses the balance; the UI warns before submitting.

### 5.8 Recurring expenses

A template stores everything needed to create an expense, plus a schedule.

- Frequency: weekly or monthly. Monthly templates keep an anchor day; a 31st anchor runs on the last day of shorter months and returns to the 31st afterwards.
- A scheduled job runs daily at 00:30 IST and once at startup:

```
for each ACTIVE template with next_run_date <= today, each in its own transaction,
after taking the lock on its circle (5.9) and only then reading the template:
    while next_run_date <= today and (end_date is null or next_run_date <= end_date):
        if payer or any participant is no longer an active member:
            status = PAUSED; needs_attention = true; log activity "needs attention"; break
        create expense dated next_run_date using the split engine
        next_run_date = advance(next_run_date, frequency, anchor_day)
    if end_date is not null and next_run_date > end_date: status = ENDED
```

- The circle lock makes concurrent runs take turns, and a run that finds nothing due does nothing. The lock is taken before the template is read, because MySQL fixes what a transaction sees at its first ordinary read. A unique key on `(recurring_id, expense_date)` is the safety net: an occurrence cannot be created twice even if two instances run the job.
- At most 120 missed occurrences are created per template in one run; the rest follow on the next.
- When a member leaves or is removed, the active templates they pay for or share in are paused and flagged in the same transaction.
- Editing a template affects future occurrences only.

### 5.9 Transaction safety

| Concern | Mechanism |
|---|---|
| Two writes in the same circle interleaving (for example, removing a member while an expense that includes them is saved) | Every ledger-changing transaction first takes `SELECT ... FOR UPDATE` on the circle row |
| Two people editing the same expense | `@Version` column; the client sends the version it loaded; a mismatch returns `409 CONFLICT_STALE_VERSION` |
| Double submit or network retry | `Idempotency-Key` header stored in a unique column; a repeat returns the original result |
| Partial writes | Expense and its splits, and the activity entry, are saved in one transaction |
| Server-side trust | The server recomputes all shares from the inputs; client-computed shares are never accepted |
| Deleting an account, which touches every circle the person is in | The circles are locked in ascending id order, then the user row, before anything is read. MySQL fixes what a transaction sees at its first ordinary read, so the list of circles to lock is read in a separate, earlier transaction; if the person turns out to have joined another circle in between, nothing is changed and the whole step is tried again (up to three times) |

## 6. Security

### 6.1 Authentication

- **Passwords:** BCrypt, strength 12. Minimum 10 characters, maximum 72 bytes, checked against a small list of very common passwords.
- **Access token:** JWT signed with HS256 using a 256-bit secret from the environment. Lifetime 15 minutes. Claims: `sub` (user id), `ep` (the account's session counter, below), `iat`, `exp`. Sent as `Authorization: Bearer`. Held in memory in the SPA, never in `localStorage`.
- **Refresh token:** 256-bit random value, stored only as a SHA-256 hash. Lifetime 30 days. Delivered in a cookie with `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`.
- **Rotation:** every refresh issues a new refresh token and revokes the old one. Reuse of a revoked token revokes the whole token family and forces a new login. One exception keeps two browser tabs from logging each other out: a token retired less than 10 seconds ago is refused without revoking the family, and the web app serialises refreshes across tabs with the Web Locks API.
- **Google sign-in is optional.** It is enabled only when `GOOGLE_CLIENT_ID` is set. When it is not, the application starts and runs normally, `/config` reports no client ID, the frontend hides the Google button, and `/auth/google` returns `404 GOOGLE_SIGN_IN_DISABLED`. Email and password authentication has no dependency on Google in code, configuration or tests.
- **Google sign-in flow (when enabled):** the browser obtains a Google ID token; the backend verifies its signature against Google's published keys, and its audience, issuer and expiry (using Nimbus JOSE, the same library that signs our own tokens), then issues our own tokens. An existing account is linked only when Google reports the email as verified. If that existing account had never verified its email, its password is cleared during linking so an attacker cannot pre-register someone else's address.
- **Ending sessions is immediate.** A token alone is not enough: on every request the filter also looks the account up (one primary-key lookup). The account must still be active, and its session counter (`users.session_epoch`) must equal the `ep` claim the token was issued with. Deleting an account, resetting or changing a password, and Google proving who owns an unverified account all raise the counter, so every access token issued before that moment is refused on its next request, not up to 15 minutes later. Without this, someone holding a still-valid access token could have used it after the account's owner had shut them out (SECURITY_REVIEW.md, finding 1).
- **Changing the password while signed in** (`POST /me/password`) ends every session, cancels any reset link already sent, and gives the browser that made the change a new refresh cookie. That browser's own access token ends with the rest; its next request gets a `401`, and the web app renews the session through the new cookie without the person noticing. Every other device is signed out.
- **Email verification and password reset:** single-use random tokens, stored hashed, expiring after 24 hours and 30 minutes respectively. A password reset ends every session at once. The "forgot password" response is identical whether or not the email exists, and takes the same time: emails are sent from a separate thread after the response. The verification email, which goes to an address nobody has yet proved they own, carries no text chosen by whoever registered.

### 6.2 Authorisation

- Default deny: every route requires authentication except the explicit public list in the API specification.
- Circle resources: membership is resolved by `CircleAccess` from the path's circle id and the caller. Child resources (expense, settlement, member) are always loaded by both their own id and the circle id, so an id from another circle cannot be reached.
- Member ids in request bodies (payer, participants, settlement parties) are resolved the same way, by id and circle id, and rejected with `400` when they are not in the circle. Composite foreign keys in the database back this up (DATABASE_SCHEMA.md 2.1).
- Outsiders get `404`. Members without the required role get `403`.

### 6.3 CSRF and CORS

- The API is stateless and authenticated by a bearer header, which browsers do not attach automatically, so Spring's CSRF tokens are disabled.
- The only cookie-authenticated endpoints are refresh and logout. They are protected by `SameSite=Strict`, an `Origin` header check against the configured app origin, and a required `X-Requested-With` header.
- Production serves the SPA and API from one origin, so CORS is off. Development allows only `http://localhost:5173`.

### 6.4 Other controls

| Threat | Control |
|---|---|
| SQL injection | JPA and parameterised queries only; no string-built SQL; sort fields come from a whitelist |
| XSS | React escapes output; no `dangerouslySetInnerHTML`; a Content-Security-Policy that allows scripts only from the site's own files and Google's sign-in script, with no inline script and no `eval` (the full header is in SECURITY_REVIEW.md section 4) |
| CSV injection | Cells starting with `=`, `+`, `-`, `@` are prefixed with `'` in exports |
| Brute force | Rate limits, with the client address worked out as in 6.5: log-in 30 per minute per address and 5 per minute per email; sign-up 20 per hour per address; forgot password and resend verification 5 per hour per address; invite preview 30 per minute per address; invite accept 20 per hour per user; confirming the current password while signed in (changing it, deleting the account) 5 per minute per user, so a stolen session cannot be used to guess the password |
| Invite link guessing or leakage | 256-bit random token, stored hashed, single use, 7-day expiry, revocable; carried in the URL fragment so it is not sent in request paths or server logs |
| Mass assignment | Request DTOs list exactly the accepted fields |
| Information leakage | Generic login failure message; `404` for foreign circles; no stack traces in responses |
| Transport | HTTPS only in production: port 80 only redirects, TLS 1.2 and 1.3, HSTS for a year. `X-Content-Type-Options`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`. Nginx sets them on the web app's pages; the API sets its own |
| Secrets | Environment variables only; `.env` is git-ignored; an `.env.example` documents the names. There is no default profile: started without one the application stops, and in production it stops if any required setting is missing, naming it (`ProdSettingsCheck`) |
| Privacy | Emails of other members are never returned by the API; only display names are shared within a circle |

### 6.5 Client addresses and trusted proxies

Several limits are counted per network address. That only means something if a client cannot choose the address it is counted under, so the rule is strict:

- **The connection is the truth.** A request is counted against the address that opened the connection to the application.
- **`X-Forwarded-For` is believed only from our own proxy.** The header is read only when the connection comes from an address listed in `barabar.security.trusted-proxies` (environment variable `TRUSTED_PROXIES`: comma-separated IP addresses or CIDR ranges, IPv4 or IPv6). From any other connection it is ignored, so a client that reaches the application directly cannot spoof its address. This holds for the loopback and private ranges too: nothing is trusted unless it is listed.
- **Nothing is trusted by default.** The list is empty unless configured.
- **Behind a trusted proxy, the header is read from the right.** The right-hand end is what our proxy wrote. Entries that are themselves trusted proxies are skipped, and the first one that is not ours is the client. Anything the client typed into the header sits further left and is never reached. An entry that is not a literal IP address stops the search; names are never looked up.
- **Mistakes stop the application at start-up:** an entry that is not an address or range, or a range that would match every address (`0.0.0.0/0`, `::/0`).
- **Only `X-Forwarded-For` is consulted,** and only for rate limiting. `Forwarded`, `X-Real-IP` and similar headers are ignored, and Spring's automatic handling of forwarded headers is switched off (`server.forward-headers-strategy: none`), so no header from a client can change what the application believes about a request.

One class, `security/ClientAddress`, implements this, and every per-address limit asks it; no controller reads the address from the request itself.

| Environment | `TRUSTED_PROXIES` | Effect |
|---|---|---|
| Local development | not set | Every request counts against the address it connected from, normally this machine. The Vite dev server's proxy adds no forwarded header and is not trusted |
| Tests | not set, except the tests of this feature | As above |
| Production behind Nginx | required; `docker-compose.prod.yml` sets it to the Nginx container's own fixed address, `172.28.0.10`, and nothing wider | Each visitor is counted separately. The production profile refuses to start without the variable. Nginx must be the only way to reach the backend (the backend's port is not published), and must set the header itself rather than pass the client's along: `proxy_set_header X-Forwarded-For $remote_addr;` |
| Production with the application exposed directly | set, but empty | The header is ignored; each connection is its own address |

Why the per-address allowances are generous: people on one college network, hostel or mobile carrier commonly share a single public address, so a tight per-address limit would stop honest users first. The limit that protects an individual account from password guessing is the per-email one, which does not depend on the address at all.

## 7. Frontend architecture

- **Routing:** public routes (landing, login, register, reset, join, legal) and an authenticated shell with nested routes. A guard redirects to login and returns the user afterwards.
- **Server state:** TanStack Query. One query key factory per feature. Every mutation invalidates the affected keys (expense writes invalidate that circle's expenses, balances, activity, the overview and insights).
- **Auth:** an auth provider holds the access token in memory, refreshes on startup and on a `401`, and queues requests during a refresh.
- **API client:** a small typed `fetch` wrapper that attaches the token, parses problem responses into a typed error, and exposes field errors to forms.
- **Money:** `parseMoney("1,200.50") -> 120050` and `formatMoney(120050) -> "₹1,200.50"` are the only conversion points. Components pass paise.
- **Split preview:** the TypeScript split engine shows live shares in the expense form; the server result is authoritative.
- **Accessibility:** semantic landmarks, labelled fields, focus-trapped dialogs, visible focus rings, `aria-live` for balance updates, and `prefers-reduced-motion` respected.

## 8. Testing strategy

### 8.1 Backend

| Level | Tooling | Coverage |
|---|---|---|
| Unit | JUnit 5, AssertJ | Split engine (all types, shared vectors, property-style random cases asserting sum equals amount), balance and simplification (invariants: nets sum to zero, payments settle every member, at most n − 1 payments), recurrence date arithmetic (month ends, leap years), money parsing, token services |
| Repository | Spring Data test slices + Testcontainers MySQL | Aggregate queries, unique and CHECK constraints, soft-delete filters |
| Integration / API | `@SpringBootTest`, MockMvc, Testcontainers | Every endpoint: success, validation failure, unauthenticated, wrong role, outsider |
| Concurrency | Integration tests with parallel threads | Two simultaneous edits of one expense (exactly one wins with 409 for the other); duplicate idempotency keys (one row); member removal racing an expense save; the recurring job run twice in parallel (one expense per occurrence) |
| Cross-circle integrity | Integration + repository | A member id from another circle submitted as payer, participant, settlement payer or receiver, or recurring participant is rejected and nothing is written; direct inserts of such rows fail on the composite foreign keys |
| Security | Integration | Authorisation matrix across all circle endpoints; refresh rotation and reuse detection; rate limits; expired and tampered JWTs |

Target: 90% line coverage on `split/` and `balance/`, 75% overall on the backend.

### 8.2 Frontend

| Level | Tooling | Coverage |
|---|---|---|
| Unit | Vitest | Money parse and format, TS split engine against the shared vectors, date helpers |
| Component | React Testing Library + MSW | Expense form in all four split modes including validation messages, settle-up dialog, balances list, auth forms, empty and error states |
| End-to-end | Playwright against the Docker Compose stack | Register and log in; create a circle; add a person and claim the invite in a second browser context; add expenses with each split type; check balances; settle up; delete and restore; export CSV; account deletion |
| Accessibility | axe checks inside Playwright | Every main page and dialog has no serious violations |

### 8.3 Financial edge cases that must have tests

Amount of 1 paisa; amounts that do not divide; percent totals of 99.99 and 100.01 (rejected); a zero share; a payer who is not a participant; a single-participant expense; a participant who has since left; settlement larger than the debt; all-zero balances (no payments); a circle with one member; the maximum amount with 50 participants.

## 9. Environments and deployment

| Environment | Setup |
|---|---|
| Development | `docker compose up` starts MySQL and Mailpit. Backend runs with the `dev` profile, frontend with `vite` and a proxy for `/api`. |
| Test / CI | GitHub Actions, four jobs: backend `mvn verify` (Testcontainers); frontend audit, lint, type-check, unit tests and build; the Playwright and accessibility suite in Chrome against the backend and MySQL; and a rehearsal that builds the production images, starts `docker-compose.prod.yml` and checks it from the outside (`deploy/rehearse.sh`), followed by a browser using the site under the production Content-Security-Policy. |
| Production | One small server with a domain name, running `docker-compose.prod.yml`: MySQL (volume-backed, not exposed to the internet), backend (Spring `prod` profile, not exposed), Nginx (the only published ports; serves the SPA, proxies `/api` and `/actuator/health`, terminates TLS with a Let's Encrypt certificate), plus two small helpers, one renewing the certificate and one taking the nightly backup. Flyway migrates on startup. A real SMTP account sends email, and STARTTLS is required. DEPLOYMENT.md is the step-by-step guide. |

Configuration (environment variables read by the backend): `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `APP_ORIGIN`, `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `MAIL_FROM`, `TRUSTED_PROXIES`, and the optional `GOOGLE_CLIENT_ID` (Google sign-in stays off when it is unset). On the server, `.env` holds the secrets plus `DOMAIN`; the Compose file derives `DB_URL`, `APP_ORIGIN` and `TRUSTED_PROXIES` from it.

Operations: Spring Actuator health endpoint, request logs with a request id and no personal data, and a nightly `mysqldump` backup kept for 30 days (`deploy/backup.sh`), with a script that restores one into a scratch database to prove it works (`deploy/restore.sh check`).

Scheduled jobs, all safe to run any number of times and all also run once at start-up: repeating expenses at 00:30 Indian time (`RecurringJob`), and the purges at 03:15 (`PurgeJob`): circles deleted more than 30 days ago are erased with everything in them, and refresh tokens, emailed links and invitations are erased 30 days after they expire.
