# Development Roadmap

## Progress record

Update this table at the end of every phase.

| Phase | Title | Status | Completed on | Notes |
|---|---|---|---|---|
| 0 | Planning and architecture | Done, awaiting approval | 2026-11-25 | Six planning documents written; review corrections applied the same day |
| 1 | Foundation | Done | 2026-11-25 | See "Phase 1 completion notes" below |
| 2 | Authentication | Done | 2026-11-25 | See "Phase 2 completion notes" below |
| 3 | Circles, members and invitations | Done | 2026-11-25 | See "Phase 3 completion notes" below |
| 4 | Expenses and the split engine | Done | 2026-11-25 | See "Phase 4 completion notes" below |
| 5 | Balances and settling up | Done | 2026-11-26 | See "Phase 5 completion notes" below |
| 6 | Overview, activity and search | Done | 2026-11-26 | See "Phase 6 completion notes" below. The core application milestone is met. Technical verification done the same day: see "Verification before Phase 7" |
| 7 | Insights, export and recurring expenses | Done | 2026-11-26 | See "Phase 7 completion notes" below. Approved 2026-11-26 |
| 8 | Account, legal pages and landing | Done | 2026-11-26 | See "Phase 8 completion notes" below. Approved 2026-11-27 |
| 9 | Hardening and deployment | Done | 2026-12-01 | See "Phase 9 completion notes" and "Phase 9 public deployment" below. Live at https://barabar.live. Approved 2026-12-01 |

All product decisions are final (PROJECT_PLAN.md section 7): Barabar, circles, placeholder members enabled, INR only, public deployment as the final target, Google sign-in optional.

Phases 1 to 6 form a complete, demonstrable core application that runs locally. Phases 7 to 9 add depth and polish, and Phase 9 ends with the public deployment.

Still to obtain, without blocking earlier phases: a Google OAuth client ID (optional, any time), and for Phase 9 a server, a domain name and an SMTP account.

---

## Phase 1: Foundation

- **Objective:** a running skeleton where frontend, backend and database talk to each other, with the design system and quality gates in place.
- **Features:** health check end to end; application shell with navigation; base components; error handling framework.
- **Modules / files:** `docker-compose.yml`, `backend/pom.xml`, `common/`, `config/`, `application*.yml`, Flyway setup; `frontend/` scaffold, `styles/tokens.css`, `components/`, `lib/api.ts`, `lib/money.ts`, `routes.tsx`, AppShell; `.github/workflows/ci.yml`; `README.md`.
- **Dependencies:** approval of Phase 0. Java 21, Node LTS and Docker installed.
- **Tasks:**
  1. Create the repository layout and Docker Compose with MySQL and Mailpit.
  2. Generate the Spring Boot project; configure profiles, Flyway, the `Clock` bean, problem-response error handler and request ids.
  3. Scaffold Vite + React + TypeScript; add Tailwind with the design tokens and self-hosted fonts.
  4. Build the base components (Button, fields, Dialog, Toast, Skeleton, EmptyState, ErrorState, LedgerRow, Amount, Seal) with a private component gallery route in development.
  5. Build the responsive AppShell (rail, top bar, bottom navigation) and the Not Found and error boundary pages. The shell shows a navigation item only once its page exists; each later phase adds its own items (UI specification section 3).
  6. Implement `parseMoney` and `formatMoney`.
  7. Set up Testcontainers, Vitest, linting, formatting and the CI workflow.
- **Expected output:** `docker compose up` plus two start commands show the shell in a browser, with a status indicator fed by the backend health endpoint.
- **Acceptance criteria:** fresh clone runs by following the README; CI is green; shell is usable at 360px, 768px and 1280px; token colour pairs pass AA contrast; an unknown route shows Not Found; a forced backend error shows the problem format.
- **Testing:** money parse and format unit tests (including bad input and Indian grouping); component tests for Button, Dialog focus trap and MoneyField; a backend context-load test against Testcontainers; error handler tests.

### Phase 1 completion notes (2026-11-25)

Verified:

- Backend: 12 tests pass (error handling in every documented shape, request ids). The application was started against MySQL 8.0.45; Flyway ran and `/actuator/health` returned `UP`.
- Frontend: 95 tests pass (money parsing and formatting, HTTP client, components, shell, routes, and WCAG AA contrast for 19 text colour pairs). Type-check, lint and production build are clean.
- In the browser: the shell at phone and desktop widths with no horizontal scroll, both fonts loaded, the dialog as a bottom sheet with focus returned on close, Not Found for an unknown address, and the status page showing both "Connected" and the "can't reach the server" state.

Not verified on the development machine, to be confirmed on the first CI run:

- The Testcontainers context test (`BarabarApplicationTests`) is skipped locally because Docker is not installed. It runs in CI.
- The CI workflow itself has not run yet; the project is not in a Git repository.
- `docker-compose.yml` is untested for the same reason.

Decisions made while building, all within the approved architecture:

| Topic | Decision |
|---|---|
| Spring Boot | 4.2.0, the current stable release |
| Tailwind | Version 4, which keeps tokens in CSS (`frontend/src/styles/index.css`); there is no `tailwind.config.ts` |
| Lint | oxlint, the linter the current Vite template ships with |
| Test runner | Vitest 3.2. Newer majors need Node 22 or 24 and the development machine has Node 23. `npm audit` reports issues in this dev-only dependency; move to the current Vitest once on an LTS Node |
| Assertions | `@testing-library/jest-dom` left out (it conflicts with Vitest 3); tests use Vitest's own assertions |
| Tokens | Added `owed-wash` (`#dfeae1`) as the green counterpart of `owe-wash`, for seals |
| springdoc-openapi | Deferred to Phase 2, when the first real endpoints exist |
| Local database | `scripts/create-local-database.sql` added for developers who use an installed MySQL instead of Docker |

## Phase 2: Authentication

- **Objective:** people can create accounts and sign in securely.
- **Features:** register, login, logout, token refresh with rotation, email verification, password reset, route guards, and optional Google sign-in that is active only when a client ID is configured.
- **Modules / files:** `V1__users_and_tokens.sql`; `security/`, `auth/`, `user/` (read-only `/me`); frontend `features/auth/`, auth provider, guarded routes.
- **Dependencies:** Phase 1. Nothing external: a Google OAuth client ID is optional and can be added at any later time.
- **Tasks:**
  1. Migration and entities for users, refresh tokens and auth tokens.
  2. Password hashing, JWT service, authentication filter, security configuration with the public route list.
  3. Auth endpoints from API specification section 2, including refresh rotation and reuse detection.
  4. Mail templates for verification and reset, sent through Mailpit in development.
  5. Google ID token verification and the account linking rules, behind a feature switch driven by `GOOGLE_CLIENT_ID`. The verifier sits behind an interface so tests use a fake and never call Google.
  6. Rate limiting on auth endpoints.
  7. Frontend pages: register, login, forgot and reset password, verify email; in-memory token handling with silent refresh; return-to-destination after login; the Google button rendered only when `/config` supplies a client ID; a user menu with the user's name and "Log out"; `/` redirecting to `/login` until Phase 8.
- **Expected output:** a user can register, receive a verification email in Mailpit, log in, stay logged in across reloads, reset a password and log out, all with no Google configuration. With a client ID set, they can also sign in with Google.
- **Acceptance criteria:** with `GOOGLE_CLIENT_ID` unset the backend starts, every email and password flow works, no Google button is shown and `/auth/google` returns `404 GOOGLE_SIGN_IN_DISABLED`; the whole test suite passes without Google credentials or network access to Google; protected routes redirect when signed out; the access token is not in `localStorage`; the refresh cookie has the specified attributes; a reused refresh token logs out that session family; wrong credentials and unknown emails give the same message; the sixth login attempt in a minute returns 429.
- **Testing:** unit tests for the JWT and token services; integration tests for every auth endpoint including expired, tampered and reused tokens, the account-linking cases (with a fake verifier), the Google-disabled case and rate limits; component tests for the forms and their errors, with and without the Google button; a Playwright flow for register, logout, login.

### Phase 2 completion notes (2026-11-25)

Verified:

- Backend: 72 tests pass, 48 of them against a real MySQL 8.0.45. They cover registration and its validation, login, access-token expiry and forgery, refresh rotation, reuse detection, the two-tab case, logout, email verification, password reset, rate limiting, Google sign-in switched off, and Google sign-in switched on with a fake verifier (new account, linking, and the pre-registration takeover case).
- Frontend: 123 tests pass. Type-check, lint and production build are clean.
- In the browser, against the running backend and MySQL: register, confirm email from the emailed link, session restored after a full page reload, log out, forgot password, reset password, old password refused, new password accepted. The access token was not in `localStorage`, `sessionStorage` or any script-readable cookie.
- With `GOOGLE_CLIENT_ID` unset, the backend starts, every flow above works, no Google button is rendered and `/auth/google` returns `404 GOOGLE_SIGN_IN_DISABLED`. No test contacts Google.

Not verified:

- **Real Google sign-in.** The server-side verification against Google's keys and the Google button's script have never run with a real client id. The rules around them are tested with a fake verifier. This needs one manual check when a client id is first configured.
- **Real email delivery.** Emails were captured in tests and printed to the log in the browser run (`MAIL_MODE=log`). SMTP sending through Mailpit or a real provider has not been exercised (no Docker on the development machine).
- **The `Secure` cookie attribute** is on by default and in production, but off in the dev profile (plain http), so tests assert `HttpOnly`, `SameSite=Strict`, path and lifetime only.
- CI and the Testcontainers path are still unexercised, as in Phase 1.

Decisions made while building:

| Topic | Decision |
|---|---|
| Google verification | Done with Nimbus JOSE (already needed for our own JWTs) against Google's published keys, instead of adding Google's client library |
| Running database tests without Docker | Set `TEST_DB_URL` (plus `TEST_DB_USER`, `TEST_DB_PASSWORD`) to point the integration tests at any empty MySQL 8 schema. Without it they use Testcontainers; with neither they are reported as skipped |
| Email in development | `MAIL_MODE=log` prints emails to the backend log when Mailpit is not running. It is refused in the `prod` profile |
| Emailed links | The token is in the URL fragment (`/verify-email#t=…`, `/reset-password#t=…`) and is removed from the address bar on arrival |
| Two tabs refreshing at once | Tabs take turns through the Web Locks API; the server also refuses, without revoking the session, a token retired less than 10 seconds ago |
| Password reset | Also confirms the email address, since following the link proves control of the inbox |
| Signed-in home page | A small Home page (name, email status, sign-in method) replaces the Phase 1 status page until Circles and Overview exist |
| API documentation | Swagger UI at `/swagger-ui.html`, dev profile only |

Bugs found by the tests and fixed in this phase: an email typed with surrounding spaces was rejected; the HTTP client failed on empty `202 Accepted` replies.

## Phase 3: Circles, members and invitations

- **Objective:** users can form circles and bring people in.
- **Features:** create, edit and delete circles; add people by name; roles; invite links and joining; leave and remove; activity entries for these events.
- **Modules / files:** `V2__circles_and_members.sql`; `circle/`, `member/`, `invitation/`, `activity/` (writer only), `CircleAccess`; frontend `features/circles/`, `features/members/`, the Join page.
- **Dependencies:** Phase 2.
- **Tasks:**
  1. Migration and entities.
  2. `CircleAccess` membership and role checks, used by every circle service.
  3. Circle, member and invitation endpoints (API sections 4 and 5).
  4. Activity writer service called inside the same transactions.
  5. Frontend: circles list, circle detail header and members strip, new and edit circle dialogs, add-a-person dialog with copy and share, member actions, circle settings, Join page with the sign-in round trip.
- **Expected output:** two users in two browsers can create a circle, add a placeholder, share the link, and have the second user claim it.
- **Acceptance criteria:** outsiders get 404 for all circle endpoints; members cannot perform admin actions (403); the last admin cannot leave or be demoted; an invite link works once and fails after expiry or revocation; the token never appears in a request path; the 51st member is refused.
- **Testing:** authorisation matrix tests (outsider, member, admin) for every endpoint in this phase; invitation lifecycle tests; component tests for the dialogs; Playwright two-context invite flow.

### Phase 3 completion notes (2026-11-25)

Verified:

- Backend: 111 tests pass, 87 of them against a real MySQL 8.0.45. The 39 new ones cover circle create, list, update and delete; the version check on edits; adding people by name; the 50-person limit; renaming; roles; the last-admin rule; leaving and removal; the invite link lifecycle (create, preview, accept once, expire after 7 days, revoke, replace, rejoin); and rate limiting on accept.
- Authorisation: one test sends every circle request as an outsider (all 404), as a plain member (403 on each admin action) and with no sign-in (401), then confirms nothing changed. Another confirms a member id from a different circle cannot be reached through your own.
- Cross-circle integrity: a direct database insert of an invitation whose member belongs to another circle is refused by the composite foreign key.
- The invite token: only its hash is stored, and a test asserts that no route under `/invitations` has a path variable, so the token can only travel in a request body.
- Frontend: 148 tests pass. Type-check, lint and production build are clean.
- In the browser, against the running backend and MySQL: one user created a circle, added "Rohit" by name and received an invite link; after logging out, a second user opened the link, saw the preview while signed out, logged in, was returned to the invitation, joined, and saw the circle as a plain member (no settings, admin-only page refused). An unknown circle showed the same "not here" page. The phone layout has no horizontal scroll.

Not verified:

- Two people using the app at the same moment in two real browsers. The walkthrough used one browser, one user after the other. Concurrency is covered by database row locks and by the version-conflict test, not by a live two-browser run.
- CI, Docker and the Testcontainers path, as in earlier phases.

Decisions made while building:

| Topic | Decision |
|---|---|
| Circle page controls | Instead of an overflow menu: a settings icon (admins only) in the header, and "Leave circle" inside your own row's dialog. The Recurring entry arrives with Phase 7 |
| Simplify-debts switch | The API accepts it now; the switch appears on screen in Phase 5, next to the balances it affects |
| Departed members | Returned by the API with their status, hidden on the circle page for now. They become visible beside their expenses from Phase 4 |
| Coming back after leaving | A returning person gets their original member row back. If the placeholder they claim already carries expenses (possible from Phase 4), they continue as that placeholder and the old row stays as a departed member |
| Removing an unclaimed placeholder | Deleted outright with its invite links, since nothing refers to it yet. From Phase 4 a placeholder with expenses is marked removed instead |
| `MemberLedger` | One class answers "is this member settled?" and "does the ledger mention them?". With no ledger tables yet both answers are fixed; Phases 4 and 5 add the real queries there, and the leave, remove and rejoin rules already call it |
| Invitation preview | Also rate limited (30 a minute per address), since it is public |
| `yourMemberId` | Added to the circle detail response so the app knows which member row is the caller's |

Bug found in the browser and fixed: opening a dialog put keyboard focus on its close button, so typing did nothing and Enter closed it. Dialogs now start in their first field, with a test.

## Phase 4: Expenses and the split engine

- **Objective:** record expenses correctly with all four split types.
- **Features:** add, view, edit, delete and restore expenses; equal, exact, percent and shares splitting; categories, date, note; expense list with paging.
- **Modules / files:** `V3__expenses.sql`; `split/` (pure), `expense/`; `src/test/resources/vectors/`; frontend `lib/split.ts`, `features/expenses/`.
- **Dependencies:** Phase 3.
- **Tasks:**
  1. Write the shared JSON test vectors first.
  2. Implement the split engine in Java and its TypeScript mirror, both passing the vectors.
  3. Migration, entities and expense endpoints (API section 6) with circle row locking, idempotency keys and version checks.
  4. Activity entries for add, update, delete and restore.
  5. Frontend: add and edit expense dialog with the live share footer, expense detail, the circle expense list, delete with undo, the stale-edit dialog.
- **Expected output:** members can add and manage expenses of every split type and see exact per-person shares.
- **Acceptance criteria:** shares always sum to the amount; the server ignores any client-sent shares; invalid splits are rejected with clear messages; a double-clicked submit creates one expense; a stale edit returns 409 and the UI offers a reload; only the creator or an admin can edit or delete.
- **Testing:** split engine unit tests covering every case in ARCHITECTURE.md 8.3 plus randomised sum checks; vector parity between Java and TypeScript; integration tests for validation, permissions, idempotency and concurrent edits; cross-circle tests (another circle's member as payer or participant is rejected with nothing written; a direct insert fails on the composite foreign keys); component tests for all four split modes; Playwright flow adding one expense of each type.

### Phase 4 completion notes (2026-11-25)

Verified:

- **Split engine.** One set of 37 shared vectors (20 valid, 17 invalid) in `backend/src/test/resources/vectors/split-vectors.json` is run by both the Java engine and its TypeScript mirror, and both pass all of them. On top of that, 7,000 randomised splits in Java and 4,000 in TypeScript check the invariants: shares add up to the amount exactly, each share is within one paisa of its true proportion (checked with exact big-integer arithmetic), and the result does not depend on the order people are listed.
- **Backend:** 194 tests pass, 129 of them against a real MySQL 8.0.45. The 42 expense tests cover all four split types through the API, every validation rule, permissions, soft delete and restore, paging, and net balances.
- **Server-side trust:** a request that included forged per-person shares was accepted for its real inputs only; the forged shares were ignored and the server's own were stored.
- **Double submit:** eight identical requests sent at the same instant with one idempotency key created exactly one expense. A repeated key returns the first expense with status 200.
- **Simultaneous edits:** two people saving the same expense at the same instant: exactly one succeeded and the other got 409, and the stored shares matched the winning amount. This and the double-submit test were stable across three further runs.
- **Cross-circle integrity:** a member of another circle was refused as payer and as participant, on create and on edit, with nothing written. Direct database inserts of an expense with a foreign payer, a share for a foreign member, and a share naming a different circle from its expense were all refused by the composite foreign keys.
- **Balances now real:** a member who owes or is owed cannot leave or be removed (`BALANCE_NOT_ZERO`), and a settled placeholder who appears in the ledger is marked removed rather than deleted.
- **Frontend:** 212 tests pass. Type-check, lint and production build are clean.
- **In the browser,** against the running backend and MySQL: a quick equal expense of ₹100.00 among three, and a ₹100.01 expense split 50/30/20 with the live preview showing ₹50.01, ₹30.00 and ₹20.00. The database then held exactly 3334/3333/3333 and 5001/3000/2000 paise.

Not verified:

- Exact-amount and shares splits were not clicked through in the browser; they are covered by component tests and by the API tests against MySQL.
- The expense detail, edit, delete and undo screens were exercised by tests only, not by hand in the browser.
- CI, Docker and the Testcontainers path, as before.

Decisions made while building:

| Topic | Decision |
|---|---|
| Arithmetic in the browser | The TypeScript engine uses BigInt, because amount × weight can exceed the range in which JavaScript numbers are exact. A test covers a case that would otherwise go wrong |
| Zero shares | Someone given ₹0 or 0%, or left with nothing when a tiny amount is divided, is not stored as part of the split |
| Balance rule brought forward | The "must be settled to leave" rule was planned for Phase 5 but is live now, since expenses already create balances. Until settlements arrive in Phase 5, the only way to reach zero is through expenses |
| Idempotency key | Must be a UUID. The form makes one when it opens and reuses it for every attempt to save |
| Editing after someone left | The edit form drops a departed person from the split and says so; the server would refuse them anyway |
| Expense list filters | The circle's list has paging and "show deleted" now. Search and filters, and the all-circles list, arrive in Phase 6 as planned |
| Restoring | From the expense list with "Show deleted expenses", and from the undo on the delete message. Restoring from the activity timeline arrives with that timeline in Phase 6 |
| Small headings | Third-level headings now use the sans face; the serif is for page titles and section headings |

## Phase 5: Balances and settling up

- **Objective:** show who owes whom and let people settle.
- **Features:** net balances; pairwise and simplified debts; the simplify toggle; record and delete settlements; zero-balance rules for leaving and removal.
- **Modules / files:** `V4__settlements.sql`; `balance/` (pure calculators and query service), `settlement/`; frontend `features/balances/`, `features/settlements/`.
- **Dependencies:** Phase 4.
- **Tasks:**
  1. Balance aggregate queries and the pure net, pairwise and simplification functions.
  2. Balances endpoint with the mode override.
  3. Settlement endpoints with permissions and idempotency.
  4. Enforce `BALANCE_NOT_ZERO` on leave and remove (wiring the Phase 3 endpoints to real balances).
  5. Frontend: balances panel, simplify switch, settle-up dialog with suggestions, settlement history, updated circle and member states.
- **Expected output:** a circle shows correct debts in both modes, and recording the suggested payments brings everyone to zero.
- **Acceptance criteria:** net balances sum to zero in every test fixture; simplified payments number at most n − 1 and settle everyone exactly; both modes give identical net balances; settling a suggested amount removes that debt; a member with a non-zero balance cannot leave.
- **Testing:** unit tests with hand-worked fixtures and randomised ledgers asserting the invariants; integration tests for the endpoint, permissions and the leave rule; cross-circle tests for settlement payer and receiver, at the API and at the foreign key; a concurrency test for member removal racing an expense save; Playwright flow from expenses to fully settled.

### Phase 5 completion notes (2026-11-26)

Verified:

- **Debt arithmetic.** `balance/Debts` is pure Java with no database. 14 unit tests cover hand-worked fixtures (including the example in ARCHITECTURE.md 5.6), ties, single paise and refusal of balances that do not add up to zero. 3,000 random sets of balances check that the simplified payments number at most n − 1, flow only from people who owe to people who are owed, and bring everyone to exactly zero. 1,500 random ledgers of expenses and settlements check that the pairwise and simplified lists both describe exactly the ledger's own net balances.
- **Backend:** 246 tests pass, 167 of them against a real MySQL 8.0.45. The 38 new integration tests cover the balances endpoint in both modes and with the mode override, the simplify setting, recording, listing, deleting and restoring settlements, every validation rule, permissions and idempotency.
- **Settling to zero:** a test reads the suggested payments from the API and records each one exactly as given; afterwards every net balance is zero in both modes and nothing is left to pay.
- **One formula for a balance:** `MemberLedger.netBalances` is the only place a net balance is computed. The circle summaries, the balances endpoint and the leave rule all ask it.
- **Leaving:** someone who owes cannot leave, cannot leave after paying part, and can leave after paying the last paisa. Someone who is owed cannot be removed.
- **Leaving while an expense is being saved:** the two requests were sent at the same instant six times. Each time exactly one won: either he left and the expense was refused, or the expense was saved and he was not allowed to leave. He never ended up outside the circle with a share to pay.
- **Double submit:** eight identical settlement requests sent at the same instant with one idempotency key recorded exactly one payment.
- **Cross-circle integrity:** a member of another circle was refused as payer and as receiver with nothing written. Direct database inserts with a foreign payer, receiver or creator, or under another circle's id, were refused by the composite foreign keys; the amount and "two different people" checks hold at the database too.
- **Frontend:** 235 tests pass (23 new). Type-check, lint and production build are clean.
- **In the browser,** against the running backend and MySQL, with a circle of four and three expenses: the panel showed 3 simplified payments and, with the switch off, the 5 pairwise debts the API reported. One payment was recorded from its row, deleted, and restored with Undo. With the switch back on, the three suggested payments were recorded one by one and the panel ended at "Everyone is square." The database held the four payments and the matching activity entries. Checked at 1440px (two columns) and at phone width (single column).

Not verified:

- A non-admin member's view (read-only simplify label, only their own payments offered) was exercised by component tests and API tests, not by hand in the browser.
- The over-payment warning and the "A different payment" path were exercised by tests only.
- The Playwright flow named in the plan was not written; the same journey is covered by the integration test above and the manual browser run. Playwright arrives with the core-journey test in Phase 6.
- CI, Docker and the Testcontainers path, as before.

Decisions made while building:

| Topic | Decision |
|---|---|
| Restore for settlements | `POST .../settlements/{id}/restore` was added (creator or admin), so deleting a payment has a real Undo, as expenses do. Restoring from the activity timeline arrives with that timeline in Phase 6 |
| Settlements are not edited | A wrong payment is deleted and recorded again, as planned; there is no edit endpoint |
| Date slack | `settledOn` may be up to one day ahead of the server's date, the same allowance expenses have for someone whose clock is ahead. The form offers nothing later than today |
| People who have left | The balances response lists a departed member only while the ledger still shows a balance for them (possible when an old expense or payment is deleted after they went), marked `active: false`. A settlement may name them, so that balance can be cleared |
| Response additions | `mode` (how the debts were worked out) and `active` on each member were added to the balances response |
| Who can record | A member records payments they made or received; only an admin records one between two other people. The form offers each viewer only what they may record |
| Activity type name | `SETTLEMENT_RECORDED`, as in DATABASE_SCHEMA.md; `SETTLEMENT_RESTORED` was added to the list |
| Two-column circle page | The balances column appears from 1280px rather than 1024px. Between the two it left too little room for expense rows, so there the page stays in one column with balances first |
| Shared test helper | The helper that fires requests at the same instant moved into the integration test base so every test class can use it |

## Phase 6: Overview, activity and search

- **Objective:** give users a home screen and a history.
- **Features:** overview statement and lists; per-circle and combined activity timelines with restore; cross-circle expense list with search and filters.
- **Modules / files:** `overview/`, `activity/` (read side), expense search queries; frontend `features/overview/`, `features/activity/`, the `/expenses` page.
- **Dependencies:** Phase 5.
- **Tasks:**
  1. Overview aggregate endpoint.
  2. Activity read endpoints with cursor paging and `canRestore`.
  3. Search and filter parameters on both expense lists.
  4. Frontend pages with their loading, empty and error states; query invalidation so every write refreshes the overview.
  5. A `dev`-profile seed (three users, two circles with a placeholder member, expenses of every split type, one settlement) so the application can be demonstrated immediately after start-up.
  6. One Playwright "core journey" test that walks the whole milestone checklist below, and a pass through every screen built so far to confirm no control lacks working behaviour.
- **Expected output:** a complete core application running locally from `docker compose up`: after login the user lands on an overview that reflects all circles, and can trace every change in Activity.
- **Acceptance criteria:** overview totals equal the sum of per-circle balances; activity shows an entry for every event type produced so far; restore from activity works and updates balances; search and filters combine correctly; a new user sees the guided empty state.
- **Testing:** integration tests for overview arithmetic, activity paging and visibility (no events from circles the user is not in), search filters; component tests for empty and error states; Playwright check that adding an expense updates overview and activity.

### Phase 6 completion notes (2026-11-26)

Verified:

- **The milestone, end to end.** `frontend/e2e/core-journey.spec.ts` drives a real browser (Edge) against the running backend and MySQL, with Google sign-in off, through every row of the milestone table below: register, verify by emailed link, log out, reset the password by emailed link, log in; create, edit and delete a circle; add two people by name; one expense of each split type with the exact shares checked; edit, delete, and restore from Activity; a second browser session registers, claims a placeholder through its invite link and adds an expense; simplified and pairwise debts with the switch; recording the suggested payments until "Everyone is square"; search by text and by category in one circle and across circles; overview totals and the combined timeline. It passed, and passed again against the same database after a backend restart.
- **Backend:** 267 tests pass, 188 of them against a real MySQL 8.0.45. The 19 new integration tests cover search (text in any case, literal `%` and `_`, category, payer, date range, combinations, paging, deleted expenses, invalid filters), the all-circles list, the overview arithmetic and the activity timeline.
- **Overview arithmetic:** the two totals equal the sums of the per-circle balances, and each per-circle figure equals what that circle's balances endpoint reports. A circle where you owe and one where you are owed are not netted against each other. "Your share this month" counts only your own shares of this month's live expenses.
- **Activity:** every event type produced so far appears, newest first, with who did it. Cursor paging returned 11 entries across three pages with no repeats and none skipped. Entries from circles the caller is not in, has left, or that were deleted are not returned, and another circle's timeline answers 404.
- **Restore from the timeline:** offered only to the creator or an admin, only on the newest deletion entry, and only while the thing is still deleted; using it puts the amount back into the balances. It works for deleted payments as well as expenses.
- **Sample data:** the development seed created three verified accounts, two circles with one unclaimed placeholder each, expenses of all four split types and one settlement, with every expense's shares adding up to its amount; it does nothing if there is already data. Confirmed again at a real start-up.
- **Frontend:** 259 tests pass (24 new). Type-check, lint and production build are clean.
- **By eye,** with the seeded data, at 1440px and at phone width: overview, the all-circles expense list, the activity timeline (all circles and one circle) and the circle page with search and category chips.
- **No dead controls:** every navigation item and button on the pages built so far leads to working behaviour. Nothing for insights, recurring expenses, account or legal pages is shown yet.

Not verified:

- CI has still never run, and it does not yet run the end-to-end test. Docker and the Testcontainers path remain unexercised on this machine.
- The end-to-end test was run in Edge only.
- Accessibility checks with axe inside Playwright (ARCHITECTURE.md section 9) are not written yet; they are scheduled with the hardening work in Phase 9.

Decisions made while building:

| Topic | Decision |
|---|---|
| `circleName` on every expense | Added to the expense response so a list spanning circles can say where each expense belongs |
| Search text | Matched literally and without regard to case; `%` and `_` are ordinary characters. An empty search is no search. More than 60 characters is a 400 |
| Activity read side | Lives in `activity/feed`, apart from the code that writes activity, so the packages depend on each other in one direction only |
| Restorable payments | `canRestore` also covers `SETTLEMENT_DELETED` entries, since Phase 5 added restore for settlements |
| Circle name in the timeline | The circle's current name is shown; the sentence itself uses the names saved when the event happened |
| Timeline paging | A "Load earlier activity" button. Automatic loading on scroll was left out: the button is predictable with a keyboard and a screen reader |
| "/" | Redirects to `/overview` (or to log in). The old Home page, which showed account details, is gone; those return on the Account page in Phase 8 |
| Circle page expenses | Search and category chips on the circle page; the full list at `/circles/:id/expenses` adds the date range. "Show deleted" is available on both |
| All-circles list | No "Add expense" and no "Show deleted" there: adding needs a circle, and deleted expenses are restored from Activity or in their circle. Opening a row loads that circle's people so edit and delete work as usual |
| Add expense from the overview | Asks which circle first (skipped when there is only one), then shows the usual form |
| Add button in the rail and the raised mobile "Add" | Not built in this phase. Adding is available from the overview and from every circle; the two shell buttons are deferred to Phase 8 with the rest of the shell's final layout |
| Balance on circle rows | Circle rows on the overview and the circles list now show "you're owed", "you owe" or "settled" |
| Sample data | Loaded by a `dev`-profile runner into an empty database only; `SEED_DEMO_DATA=false` switches it off. The three accounts and their shared development password are in the README |
| End-to-end test and rate limits | Each run registers two accounts and the server allows five registrations an hour from one address, so a third run within the hour needs a backend restart (the limits are held in memory). The limits were left as they are |
| Reading emails in the end-to-end test | From the backend log (`MAIL_MODE=log`), so it needs no Docker and no Mailpit |

### Verification before Phase 7 (2026-11-26)

Requested after Phase 6 was approved. Phase 7 has not been started.

| Check | Result | Detail |
|---|---|---|
| CI configuration, by inspection | Passed | `.github/workflows/ci.yml` and `docker-compose.yml` parse as valid YAML. The workflow has two jobs, backend (`mvn -B verify`, Java 21) and frontend (`npm ci`, lint, type-check, test, build, Node 24), on every push and pull request, with read-only permissions |
| Running the workflow on GitHub | **Could not be run** | The project is not a Git repository and has no GitHub remote, and neither the GitHub CLI nor a local Actions runner is installed. CI has therefore still never executed |
| Every command the workflow runs, run here exactly as written | Passed | Backend `mvn -B verify`: 267 tests, 0 skipped, application jar built (the first time the build has gone past the test phase). Frontend: `npm ci` from the lock file in a clean copy, then lint, type-check, 259 tests and the production build |
| Things that differ on the CI machine | Passed | Both suites were run in UTC, the CI machine's time zone, rather than Indian time. All 313 relative imports were checked against the exact spelling of the files on disk, since Linux is case-sensitive and Windows is not |
| The Docker-based database path in CI (Testcontainers) | **Could not be run** | Needs Docker. The integration tests ran against a MySQL 8.0.45 installed on this machine instead |
| Docker set-up from the README | **Could not be run** | Docker, Docker Compose, Podman and WSL are all absent on this machine. The Compose file was checked by inspection only: MySQL 8.0 with a health check and a named volume, and Mailpit. Docker here only supplies MySQL and the mail catcher; the application itself runs on the host until Phase 9 adds production images |
| The README's non-Docker path | Passed | Own MySQL 8, `scripts/create-local-database.sql`, backend and frontend started as documented. In addition the packaged jar (`java -jar`) was started and used for the browser runs below |
| Core journey in Chrome | Passed | Chrome and Edge, both against the packaged jar |
| Accessibility audit | Passed after three fixes | `frontend/e2e/accessibility.spec.ts`, 11 checks, four consecutive passes across Chrome and Edge. Details below |
| Sign-up rate limit | Not appropriate as it stood; **changed after approval** | Details and the decision below |

Problems found, and what was done:

| Finding | Action |
|---|---|
| If the CI machine ever had no Docker, the 188 database tests would be skipped and the build would still be green | Fixed. When the `CI` environment variable is `true` (GitHub Actions sets it), a missing database now fails the tests instead of skipping them. Checked in all three cases: CI without a database fails, a developer machine without one still skips, CI with one runs |
| Buttons whose spoken name did not contain their visible text (the member rows, and the account button on phones), which matters for people who use voice control (WCAG 2.5.3) | Fixed. Member rows are now named "Manage" followed by their visible text; the decorative initials in a seal are drawn by CSS instead of being text |
| A field with a hint kept pointing at the hint after an error had replaced it on screen | Fixed. A field points at its error when there is one, otherwise at its hint |
| The dependency audit reports 3 advisories (2 critical) in the test runner, Vitest 3, and none in anything shipped to users (`npm audit --omit=dev` is clean) | Not changed. Vitest is held at version 3 because newer versions do not support the odd-numbered Node 23 on the development machine. Moving to Node 22 or 24 and then upgrading Vitest removes them; recorded for Phase 9 |
| CI does not run the end-to-end or accessibility tests | Not changed. They need a running backend and database in the workflow; adding that without being able to run the workflow would be guesswork. Recorded for Phase 9 |
| Every per-address limit can be dodged by sending a made-up `X-Forwarded-For` header | Not changed; see below |

Accessibility audit, what was covered:

- **Automated rule scan** (axe, WCAG 2.0 and 2.1, levels A and AA) of 7 signed-out pages, 7 signed-in pages, 7 dialogs and 3 screens at phone width, including forms with their error messages showing. No violations remain.
- **Keyboard:** logging in without a mouse; the skip link is the first stop and works; every control on the circle page is reachable with Tab and has a name; a dialog opens from the keyboard with focus in its first field, keeps focus inside through 40 Tab and Shift+Tab presses, closes with Escape and returns focus to the button that opened it; category chips move with the arrow keys and the switch flips with Space.
- **Focus:** links, buttons, text fields, chips, the switch and list rows all show a 2px outline when focused from the keyboard.
- **Form errors:** an invalid field is marked invalid and tied to its message; a failed log-in is announced as an alert; confirmations are announced politely without moving focus.
- **Not covered:** a screen reader was not used, and nothing was checked at 200% zoom or in a high-contrast mode. This was a basic audit, not a conformance assessment.

Sign-up rate limit, the review:

- **What it is:** 5 sign-ups an hour from one network address. Logging in is limited to 5 attempts a minute per address and 5 a minute per email. The counts are held in memory and reset when the server restarts.
- **Why 5 an hour is too low for the intended use:** people on the same college Wi-Fi, hostel network or mobile carrier usually share one public address. A class trying the application together, which is the most likely first real use of this project, would be stopped after the fifth sign-up for the rest of the hour, and the sixth person to log in within a minute would be refused too.
- **A second, more serious problem found while reviewing it:** the server currently believes the `X-Forwarded-For` header from any client. Measured against the running application: after the limit was reached, 8 further log-in attempts that each claimed a different address were all let through. So the limits stop honest users on a shared network while not stopping someone deliberately abusing sign-up or guessing passwords. (Guessing one account's password is still held back by the per-email limit, which does not depend on the address.)
- **Recommended at the time (see the decision that follows):**
  1. Trust forwarded addresses only from our own proxy (`server.forward-headers-strategy: native`, which believes the header only when the request arrives from a private-network proxy such as the Nginx container planned for Phase 9). Measured with that setting and this client not on the trusted list: the same 8 attempts were cut off after 5. This must be settled together with the hosting set-up, because on a host whose proxy is not on a private network the same setting would make every user appear to share one address.
  2. Raise the per-address allowances to suit shared networks, for example 20 sign-ups an hour and 30 log-in attempts a minute per address, while keeping the per-email log-in limit at 5 a minute, which is the one that protects an individual account.
- Neither change was made during verification: the first depends on a deployment decision, and the second loosens a security setting, which is a decision for the project owners rather than a side effect of verification.

Decision and implementation (2026-11-26). The project owner approved the following, and with it Phase 6 and this verification:

| Decision | Implemented as |
|---|---|
| Sign-up: 20 an hour per address | `REGISTER_PER_IP` |
| Log-in: 30 a minute per address | `LOGIN_PER_IP` (also applies to Google sign-in) |
| Log-in: stays at 5 a minute per email | `LOGIN_PER_EMAIL`, unchanged |
| Never trust `X-Forwarded-For` from arbitrary clients; an explicit list of trusted proxies by IP or CIDR; forwarded addresses believed only through such a proxy; direct requests cannot spoof | `security/ClientAddress` and `barabar.security.trusted-proxies` (`TRUSTED_PROXIES`), empty by default. Spring's automatic forwarded-header handling is switched off. Described in ARCHITECTURE.md section 6.5, with the local and production configurations |
| No other protection weakened | Forgot-password, resend-verification, invite-preview and invite-accept limits are unchanged, as are the origin check, cookie settings and everything else |

Verified:

- **Backend:** 302 tests pass (35 new). The address logic has unit tests for direct connections, a trusted proxy, client-typed header entries, chains of proxies, CIDR ranges, IPv6, malformed entries and configuration mistakes.
- **Through the whole application:** with nothing configured, 30 log-in attempts that each claimed a different address were allowed and the 31st refused, and the same from loopback and private addresses; the 21st sign-up from one connection was refused whatever the header said. Behind the configured proxy, 40 different clients were all served, one client was cut off at 30 even while varying what it typed into the header, and a request that did not come through the proxy was not believed.
- **Against the running server,** with the probe that exposed the problem: by default 34 attempts claiming 34 addresses gave 30 allowed and 4 refused. With this machine listed as the trusted proxy, 34 different claimed clients were all allowed and one claimed client was cut off at 30. A range of `0.0.0.0/0` stopped the server at start-up.

Still to do in Phase 9, when the server exists: set `TRUSTED_PROXIES` to the real Nginx address or network, write the Nginx line that overwrites the header, and confirm from outside that the backend port is not reachable directly.

### Milestone: demonstrable core application

Phase 6 is not complete until every item below works end to end in the running application, with Google sign-in switched off, and is covered by the core journey test.

| Capability | Demonstrated by | Built in |
|---|---|---|
| Authentication | Register, verify by email (Mailpit), log out, log in, reset password | Phase 2 |
| Circles | Create, edit and delete a circle | Phase 3 |
| Placeholder members | Add a person by name, include them in an expense, then claim them through an invite link from a second account | Phases 3 and 4 |
| Expenses | Add, edit, delete and restore | Phase 4 |
| All split types | One expense each of equal, exact, percent and shares, with correct shares shown | Phase 4 |
| Balances | Net position, pairwise debts and simplified debts, with the toggle | Phase 5 |
| Settlements | Record the suggested payments until everyone is at zero | Phase 5 |
| Activity | Every action above appears in the timeline; a deleted expense is restored from it | Phase 6 |
| Search | Find an expense by text and by category, in one circle and across circles | Phase 6 |

What the milestone deliberately does not include: insights, CSV export, recurring expenses, the Account page, account deletion, legal pages and the landing page (Phases 7 and 8), and the public deployment (Phase 9). No navigation item or control for these exists yet at this point.

## Phase 7: Insights, export and recurring expenses

- **Objective:** add analysis, data portability and automation.
- **Features:** insights by category, month and circle with a date range; CSV export; recurring expense templates with the scheduled job.
- **Modules / files:** `V5__recurring.sql`; `insight/`, `export/`, `recurring/`; frontend `features/insights/`, `features/recurring/`, the Repeat control in the expense dialog.
- **Dependencies:** Phase 6.
- **Tasks:**
  1. Insight aggregate queries and endpoint, with largest-remainder percentages.
  2. Streaming CSV writer with injection-safe cells.
  3. Recurring migration, endpoints, recurrence date arithmetic and the scheduled job with locking and catch-up.
  4. Frontend: insights page with accessible SVG bars, export button, recurring list and editor, "Needs attention" state.
- **Expected output:** users can see where their share went, download their data, and have rent-style expenses appear automatically.
- **Acceptance criteria:** insight totals match the sum of the user's shares in range; percentages sum to 100; the CSV opens correctly in Excel and Google Sheets with rupee symbols and Unicode names intact; a monthly template on the 31st produces 28 or 29 Feb then 31 Mar; running the job twice creates no duplicates; a template whose participant left is paused and flagged.
- **Testing:** unit tests for recurrence dates (month ends, leap years, weekly) with a fixed clock; integration tests for the job including parallel runs and catch-up after downtime; cross-circle tests for recurring payer and participants, at the API and at the foreign key; insight arithmetic tests; CSV content and escaping tests; component tests for the charts' text alternatives.

### Phase 7 completion notes (2026-11-26)

Built: insights (by category, month and circle, with a period and circle filter), the CSV download of a person's data, and repeating expenses (templates, the daily job, the Repeat control in the expense form, and a page to manage them). Phase 8 has not been started.

Verified:

- **Backend:** 368 tests pass, 238 of them against a real MySQL 8.0.45, with `mvn -B verify` run in UTC as on the CI machine; the application jar builds. 66 of the tests are new in this phase.
- **Recurrence dates** (unit tests, no database): weekly across month, year and leap-day boundaries; a monthly schedule on the 31st gives 31 Dec, 31 Jan, 28 Feb, 31 Mar, 30 Apr and keeps returning to the 31st; 29 Feb in leap years, and 28 in 2100.
- **The daily job** (against MySQL):
  - A monthly template on the 31st, left unprocessed for four months as if the server had been off, produced exactly 31 Dec, 31 Jan, 28 Feb and 31 Mar in one run.
  - Running the job three times in a row created nothing extra. Six runs started at the same instant over two templates created each occurrence exactly once. The database itself refuses a second expense for the same template and date.
  - An end date stops a template and marks it ended. A paused template is skipped, and resuming continues from the next occurrence on or after today without filling in what was missed.
  - A template whose participant is no longer in the circle is paused and flagged once, with nothing created, rather than split some other way.
- **When someone leaves:** the repeating expenses they pay for or share in are paused and flagged; resuming is refused until the split is edited, after which it works. A placeholder named only in a template is marked removed, not deleted.
- **Editing and deleting:** an edit changes future occurrences only. Deleting a template keeps the expenses it created, as ordinary expenses. Moving a generated expense to another date detaches it from its template, and the schedule carries on.
- **Cross-circle integrity:** a member of another circle was refused as payer and as participant of a template, on create and on edit, with nothing written. Direct database inserts mixing circles were refused by the composite foreign keys.
- **Insights arithmetic:** the total equals the sum of the caller's shares in range, checked against the ledger; the category, month and circle breakdowns each add up to the total; category percentages add up to exactly 100.00% (largest-remainder rounding, with 3,000 random cases); settlements, deleted expenses, other people's shares, and circles the caller has left or that were deleted do not count. Exactly 24 months is accepted and a day more is refused.
- **CSV:** UTF-8 with a byte-order mark, CRLF line ends, one row per share and one per settlement, rupee signs and Devanagari names intact, commas and quotes quoted. Cells beginning with `=`, `+`, `-` or `@` (and a tab or carriage return before them) are defused in descriptions, names and notes. Deleted items and other people's circles are left out, and the response is marked not to be cached.
- **Frontend:** 281 tests pass (22 new), in UTC. Type-check, lint and production build are clean. `npm audit --omit=dev` reports nothing.
- **In real browsers,** Chrome and Edge, against the running application (`frontend/e2e/insights-export-recurring.spec.ts`): the three insight breakdowns on screen each add up to the total shown; the CSV is downloaded as a real file and its bytes checked; a repeating expense is added (its first expense appears at once), paused, resumed, edited and deleted, and the expense it created remains at its original amount; the activity timeline tells the story; nothing overflows at phone width.
- **Regression:** the core journey and the accessibility audit still pass in both browsers. The audit now also scans the insights page (including its custom-range error), the repeating expenses page and the repeating form, and checks that every bar of the month chart can be reached with Tab and names its month and amount. All 14 browser tests pass in each browser.
- **Screenshots** of the new screens are in `docs/screenshots/phase-7/`.

Not verified:

- **The CSV was not opened in Excel or Google Sheets.** Its format was checked byte by byte (byte-order mark, encoding, line ends, quoting), which is what those programs need, but the acceptance criterion "opens correctly in Excel and Google Sheets" has not been confirmed by opening it in either.
- The job's own schedule (00:30 Indian time each day) was not waited for; the job was run directly, and once at a real start-up.
- The "needs attention" notice on the circle page and on the repeating expenses page was exercised by component tests and API tests, not by hand in a browser.
- CI on GitHub, Docker and the Testcontainers path, as before.

Problems found and fixed while building:

| Problem | Fix |
|---|---|
| The job read a template before taking the circle's lock. MySQL fixes what a transaction can see at its first ordinary read, so a second run waiting for the lock could have acted on out-of-date data. The unique key would have stopped a duplicate, but only by failing | The job now takes the lock before reading anything, and a comment says why |
| On a phone the month chart was scaled down as a whole, making its labels too small to read | The chart is drawn at the real width of its container, so text keeps its size; amount labels appear only when there is room, and the figures are always available as a table and on focus |
| The accessibility scan of the new form found an invalid label on the per-person share column of the expense form (present since Phase 4, visible to the scan only when the column is empty) | Replaced with text for screen readers |

Decisions made while building:

| Topic | Decision |
|---|---|
| "Needs attention" | A new column `needs_attention` on `recurring_expenses` marks a template the system paused because someone in it left. It is separate from the status, so a template a person paused on purpose is not confused with one that needs fixing |
| Locking in the job | The job takes the circle's lock, like every other change to a ledger, instead of locking the template row with `SKIP LOCKED` as first sketched. One lock order everywhere rules out deadlocks with people editing at the same time; the unique key remains as the safety net |
| Catch-up limit | At most 120 missed occurrences per template in one run; any more follow on the next run |
| Start date on edit | A template's dates are fixed once it exists: an edit can change what is charged, how it is split, how often and when it ends, and takes effect from the next occurrence |
| Ended templates | Giving an ended template a later end date brings it back from today, without filling in the gap |
| Generated expenses | Created with no actor in the timeline ("was added because it repeats"); the person who set the template up is shown as having added the expense. An expense records the template it came from |
| `RECURRING_DELETED` | Added to the activity types, so deleting a template is in the timeline too |
| Where the download lives | On the Insights page for now. The Account page, where the plan puts it, arrives in Phase 8 |
| Repeat control | In the expense form under "More options" when adding. Choosing it sends the form to the repeating endpoint and turns "Date" into "Starts on", which must be today or later. An existing expense cannot be turned into a repeating one |
| Sample data | The development seed now includes two repeating expenses, one of which has already produced its first expense |

## Phase 8: Account, legal pages and landing

- **Objective:** complete the account lifecycle and the public face of the product.
- **Features:** profile editing; change or set password; account deletion with preview; Privacy and Terms pages; landing page with the interactive demo.
- **Modules / files:** `user/` (write side, deletion service); frontend `features/account/`, `features/legal/`, `features/landing/`.
- **Dependencies:** Phase 7 (export lives on the account page; the demo reuses `lib/split.ts` and the balance display components).
- **Tasks:**
  1. Profile, password and deletion endpoints (API section 3), including admin transfer and circle deletion rules.
  2. Account page sections and the delete-account dialog driven by the deletion preview.
  3. Write the Privacy and Terms content for our app.
  4. Landing page and demo, using a small TypeScript port of the net and simplification functions checked against the shared vectors.
- **Expected output:** a visitor can understand the product from the landing page, and a user can manage and delete their account.
- **Acceptance criteria:** after deletion the user cannot log in, their personal data is gone from the database, and other members' balances are unchanged; sole-admin circles transfer or are deleted as specified; the landing demo's figures match the backend for the same inputs; the landing page scores at least 90 for performance and accessibility in Lighthouse.
- **Testing:** integration tests for each deletion scenario; unit tests for the demo's calculations against the vectors; component tests for account forms; Playwright flows for account deletion and for landing to registration.

### Phase 8 completion notes (2026-11-26)

Built: profile editing, changing or setting a password, deleting an account with a preview of what it affects, the Account page, the Privacy and Terms pages, the landing page with its interactive example, and the two "Add expense" buttons in the shell that Phase 6 deferred. Phase 9 has not been started.

Verified:

- **Backend:** 427 tests pass, 275 of them against a real MySQL 8.0.45, with `mvn -B verify` run in UTC as on the CI machine; the application jar builds. 59 of the tests are new in this phase.
- **After deletion the person cannot get in:** log-in with the old password is refused; both refresh cookies are refused; access tokens that had not yet expired are refused on every kind of endpoint, at once; a password-reset request sends nothing.
- **Personal data is gone from the database:** after deleting an account that had a phone number, a Google link, a renamed circle name, payments in both directions and a pending reset link, every text and JSON column of every table was searched for the name, the phone number and the Google identifier, and none was found. The user row holds only "Deleted user" and `deleted-{id}@invalid`. The same address can register again as a new, unconnected account.
- **Nobody else's balance changes:** the balances response of a circle was byte-for-byte the same before and after, apart from the name. Expenses stay.
- **Each deletion scenario:** a member who is square leaves their circles; one who is not stays as "Deleted user" until settled and removed, and can be neither invited nor made admin; rows in circles left earlier and in already-deleted circles are renamed too; repeating expenses that include the person are paused and flagged; an account without a password needs only the typed word.
- **Sole-admin rules:** the role passes to the longest-standing active member with an account (not to an earlier placeholder, and not to another deleted account); a circle with another admin carries on unchanged; a circle with nobody left who can sign in is deleted. The preview reports exactly what then happens, and shows only the caller's own circles.
- **At the same moment:** two members of the same two circles deleting their accounts together both succeed with no deadlock; deleting while someone else adds an expense that includes the person leaves a ledger that adds up, whichever goes first.
- **Profile and password:** names and phone numbers are validated and normalised; a name change leaves circle names alone; changing the password ends every other session, keeps this browser signed in through a new cookie, and cancels an earlier reset link; a wrong current password changes nothing; guessing it is limited to 5 tries a minute per account.
- **The landing example matches the backend:** `debt-vectors.json` holds 22 ledgers, including all 12 states the example can be in. The backend produces their balances and payments through its real API against MySQL (`DebtVectorsTest`), the TypeScript port produces the same (`debts.test.ts`), and the example's own ledger is checked field for field against the vectors (`landing.test.tsx`). The port also passed 2,000 random ledgers: balances add up to zero and the payments settle them exactly.
- **Frontend:** 352 tests pass (71 new), in UTC. Type-check, lint and production build are clean. `npm audit --omit=dev` reports nothing.
- **In real browsers,** Chrome and Edge, against the running application (`frontend/e2e/account-landing.spec.ts`): the landing example by mouse and by keyboard, sending nothing to the server; landing and legal pages at phone width with no sideways scroll; legal pages opening at their top with working contents links; landing to registration; profile saved and still there after a reload; password changed with this browser staying signed in; an expense added from the rail's button; a second person joining by invite link; the delete dialog showing the real balance, the circle to be deleted and the new admin; a wrong password refused; deletion; and what the second person then sees (the same ₹450.00 owed to "Deleted user", the admin role, a timeline with no trace of the name).
- **Accessibility:** the automated scan now also covers the landing page (two states, and phone width), Privacy and Terms, the Account page (with and without field errors), the delete dialog and both "Add expense" buttons, with no violations. All 15 browser tests pass in each browser.
- **Screenshots** are in `docs/screenshots/phase-8/`.

Not verified:

- The Privacy and Terms texts were written by the project team's tooling, not by a lawyer, and have not had a legal review.
- Real Google sign-in on the Account page (the "Linked" line and setting a first password) was exercised with a simulated Google-only account, not a real one.
- Docker, the Testcontainers path and CI on GitHub were verified the next day; see below.

Docker verification (2026-11-27), once Docker was installed on the development machine (Docker 29.9.3, Compose 5.7.1):

- `docker compose up -d` started MySQL 8.0 and Mailpit, both reporting healthy.
- The backend, started with its default settings, connected to that MySQL, applied all five migrations and loaded the sample data; a sample account logged in.
- A new registration's verification email was delivered over SMTP and appeared in Mailpit. This is the first time email was sent through the real mail path rather than printed to the log.
- `mvn -B verify` with no `TEST_DB_URL` and `CI=true` ran all 427 tests against a MySQL container started by Testcontainers, with none skipped. This is the path the CI workflow uses.

CI on GitHub (2026-11-27): the project was pushed to a private repository and the CI workflow ran for the first time.

- **Backend job:** passed on the first run. All tests ran against the MySQL container that Testcontainers starts on the runner.
- **Frontend job:** failed on the first run and passes now. 31 tests that navigate between pages failed on the runner's Node 24, though all 352 passed on the development machine's Node 23. Cause: jsdom replaces `AbortSignal` with its own, the router hands such a signal to Node's `Request`, and Node 24 refuses a signal that is not its own. The test environment (`frontend/src/test/jsdom-environment.ts`) now keeps Node's own `AbortController` and `AbortSignal`. This was a fault in the test set-up, not in the application: a browser has only one `AbortSignal`.
- Both jobs are green on the second run. CI still does not run the browser (end-to-end) tests; that remains a Phase 9 task.

Lighthouse (2026-11-27, Lighthouse 12 against the production build served by `vite preview`, with the backend running):

| Run | Performance | Accessibility | Best practices | SEO |
|---|---|---|---|---|
| Mobile (simulated slow phone and network) | 93 | 100 | 96 | 91 |
| Desktop | 100 | 100 | 96 | 91 |

The acceptance criterion, at least 90 for performance and accessibility, is met in both. Mobile: first paint 2.5 s, largest paint 2.7 s, 30 ms blocked, no layout shift. Three smaller findings: the browser logs the expected 401 from the session check for a signed-out visitor; no source maps are published (deliberate); and there was no `robots.txt`, which has been added (`frontend/public/robots.txt`) but not re-measured. The numbers come from a local server; they should be measured again on the public deployment in Phase 9.

Problems found and fixed while building:

| Problem | Fix |
|---|---|
| An access token stays valid for up to 15 minutes, so a deleted account could have gone on reading and writing in circles where its row was still active | The authentication filter now also checks that the account is active, on every request |
| The refresh cookie is sent only to `/api/v1/auth`, so the password endpoint cannot tell which session is "this one" in order to keep it | It ends every session and hands this browser a new one in the same response |
| The activity timeline keeps copies of names, which would have survived deletion | Those copies are overwritten for the deleted member, in entries about them and about their payments |
| Edge drew its own show-password button beside ours | Edge's is hidden |
| Pages opened from a link low on a long page started scrolled down | The router now restores scroll position: a new page starts at its top |

Decisions made while building:

| Topic | Decision |
|---|---|
| `accountDeleted` on a member | Added to the Member shape. A deleted account's row keeps its link to the anonymised user, as the schema document says, which stops anyone claiming it through an invite link; `hasAccount` is reported as false for it and the new flag tells the two cases apart |
| `ACCOUNT_DELETED` | A new activity type, recorded without a name or an actor, so the other members can see why someone became "Deleted user" |
| Rate limit | `PASSWORD_CHECK_PER_USER`: 5 a minute, shared by changing the password and deleting the account. No existing limit was changed |
| Name change | Changing the account name does not rename the person inside their circles; that stays a per-circle choice, and the form says so |
| After deletion | A "Your account is deleted" page at `/goodbye`, shown only straight after deleting |
| Where the download lives | Moved from Insights to the Account page, as planned; Insights links to it |
| Log out on phones | The avatar in the top bar now opens the Account page, which has "Log out", instead of a sheet |
| Contact address | Comes from `VITE_CONTACT_EMAIL` when the frontend is built. Without it the legal pages say there is none, rather than showing an invented one. Set on 2026-11-27 to the team's project address, in `frontend/.env.production`, which is committed because it holds only public settings; development and test runs do not read it |
| Statements in the Privacy page that depend on Phase 9 | "A deleted circle is erased 30 days later" and "backups hold erased data for up to 30 days" describe the purge job and backup script that Phase 9 builds. Phase 9 must make them true before the public launch, or change the text |

## Phase 9: Hardening and deployment

- **Objective:** make the application safe for real users and put it on the public internet. Public deployment is the final target of the project.
- **Features:** security headers, production configuration, full end-to-end suite, accessibility pass, public deployment over HTTPS on our own domain, real email delivery, backups, final documentation.
- **Modules / files:** Nginx configuration with TLS, production Dockerfiles and Compose file, `application-prod.yml`, purge jobs, backup script, `e2e/`, `README.md`, a deployment guide, a user guide and the project report material.
- **Dependencies:** Phase 8. A server, a domain name and an SMTP account. A Google OAuth client ID with the production origin registered, if Google sign-in is to be enabled publicly.
- **Tasks:**
  1. Security headers (CSP, HSTS and the rest), production cookie and CORS settings, secrets from the environment.
  2. Nightly purge jobs (expired tokens, old soft-deleted circles) and the backup script.
  3. Complete the Playwright suite and axe checks; fix findings. Run the end-to-end and accessibility tests in CI. Move development to Node 22 or 24 and upgrade Vitest to clear its advisories. Set `TRUSTED_PROXIES` for the real proxy, have Nginx overwrite `X-Forwarded-For`, and confirm the backend cannot be reached except through it (ARCHITECTURE.md section 6.5).
  4. Review against the OWASP Top 10 and rerun the full authorisation matrix.
  5. Performance check with seeded data (50 members, 5,000 expenses in a circle); add indexes if any query is slow.
  6. Build production images; provision the server; point the domain at it; configure Nginx with a Let's Encrypt certificate and automatic renewal; set production secrets and SMTP.
  7. Deploy, then smoke-test on the public URL: register with a real email address, verify, create a circle, add an expense, settle up.
  8. Schedule the nightly database backup and test one restore.
  9. Finish the README and the deployment guide.
  10. From Phase 8: measure Lighthouse again on the public deployment (locally: 93 mobile, 100 desktop for performance). The contact address is set (`frontend/.env.production`, 2026-11-27). Check every statement on the Privacy page against the deployed system, in particular the 30-day purge of deleted circles and a backup retention of at most 30 days. Have the Privacy and Terms texts reviewed.
- **Expected output:** Barabar running at a public HTTPS URL, with documentation that lets someone else redeploy it.
- **Acceptance criteria:** all test suites pass in CI; no serious axe violations; no endpoint returns another user's data in the authorisation matrix; circle pages respond within 500 ms on the seeded data set; the public site is reachable only over HTTPS with a valid certificate; verification and reset emails arrive at a real inbox; MySQL is not reachable from the internet; the development seed data and API documentation pages are absent in production; a backup has been restored successfully; a fresh server can be deployed by following the guide alone.
- **Testing:** the complete regression run; security header checks; load smoke test; a manual test pass on a phone, a tablet and a desktop browser.

### Phase 9 completion notes (2026-11-27)

Built: security headers; a fix for an account-takeover flaw found in review; purge jobs; production Docker images, Nginx configuration with HTTPS, and the production Compose file; backup and restore scripts; a rehearsal script that proves the production stack on any machine; the end-to-end, accessibility and rehearsal jobs in CI; the Vitest upgrade; the deployment guide, user guide, security review and project report material.

**Not done: the public deployment.** Tasks 6 to 8 need a server, a domain name and an email sending account, which the project does not have yet. Nothing has been put on the public internet. What exists instead is the complete deployment, rehearsed locally and in CI with a self-signed certificate and a local mail catcher in place of Let's Encrypt and a real mail provider. DEPLOYMENT.md is the guide to follow once the three things are available.

Verified:

- **Backend:** 458 tests pass with `mvn -B verify`, against MySQL 8 in Docker (Testcontainers). The new ones cover the purge jobs, the session counter, the security headers, the production profile, the authorisation matrix and performance.
- **Authorisation matrix** (`AuthorizationMatrixTest`): all 51 routes, checked against the application's own routing table so that none can be missing. Without a sign-in or with a forged token: 401 on everything that is not public. An outsider and a former member: 404 on every circle route, identical to a circle that does not exist, and no response contains anything from the circle. A plain member: 403 on everything reserved to an admin or to the creator. Another circle's ids used under one's own circle: 404, and 400 when named in a request body. After every attempt the circle's rows are compared with before: nothing was written. No response to a member contains anyone's email address.
- **Performance** (`PerformanceTest`): one circle with 50 members, 5,000 expenses, 39,967 shares, 500 settlements and 5,000 timeline entries. Every circle page answers in 10 to 90 ms (median of 9 requests, after warm-up) against a limit of 500 ms. In the last full run one single request of the 135, to the balances page, took 573 ms; its other eight took under 80 ms. The test judges the median. The slowest request of all is the CSV export of everything, about 340 ms for 4.5 MB. No index needed adding.
- **Purge jobs** (`PurgeTest`): a deleted circle is kept for 30 days and then erased with every row in every table it owns, while another circle with the same people is untouched; a live circle is never erased; a circle deleted because its only admin closed their account is erased the same way; tokens and invitations go 30 days after expiry and not before; running the job repeatedly, or four times at the same instant, is harmless.
- **Sessions end at once** (`SessionEndingTest`, `GoogleSignInTest`): after a password reset or change, every access token issued before is refused immediately; the browser that changed the password carries on through its new cookie; an ordinary refresh or second log-in ends nothing.
- **Production profile** (`ProdProfileTest`): no sample data and no seed bean; API documentation and every actuator endpoint except health are absent, signed in or not; the session cookie is `Secure`, `HttpOnly`, `SameSite=Strict`; only the configured origin may call from a browser; the application refuses to start if any one of the eleven required settings is missing (naming it), with no profile at all, with an origin that is not HTTPS, or if told to print emails to the log.
- **Frontend:** 352 tests pass on Vitest 4.1.12; lint, type-check and production build are clean; `npm audit` reports 0 advisories (it reported 3, two of them critical, in the test tooling before the upgrade).
- **The production stack, rehearsed** (`deploy/rehearse.sh`, 51 checks, all passing on this machine): the real images build and all services become healthy. From the outside: plain HTTP redirects to HTTPS and ignores a forged Host header; HSTS, the Content-Security-Policy and the other headers are present on pages and files; hashed files are cached for a year and the page itself is not; the API carries its own headers with none duplicated; the API documentation, the Swagger page, the actuator index and the development sample account are all absent; a cookie request from another origin is refused; an oversized request is refused. The backend and MySQL cannot be reached except through Nginx, and only the web container publishes ports. The backend runs the production profile as a non-root user. A new account registers, the verification email is really sent over SMTP with a link to the HTTPS address, and the link works. Forty sign-in attempts each claiming a different address in `X-Forwarded-For`, `Forwarded` and `X-Real-IP` are still rate-limited as one visitor. A backup is written, readable by its owner only, restores into a scratch database with all 13 tables, and contains the account just created.
- **In a browser under the production security policy** (`production-stack.spec.ts`, Edge): landing, legal, log-in and registration pages, creating a circle through a dialog, Overview, Activity and Insights, and a reload that keeps the session, with no policy refusal, script error or failed request. Both fonts load. The contact address appears on the Privacy page.
- **End-to-end and accessibility:** all 17 browser tests pass (the 15 from earlier phases, re-run after this phase's changes, plus the 2 above).
- **CI on GitHub:** all four jobs passed on the first push of this phase (commit `4a203a1`, 2026-11-27): backend, frontend, end-to-end and accessibility in Chrome, and the production stack rehearsal with the browser check under the production security policy. On the CI machine no setting is present in the environment, so the start-up check was exercised for all eleven required settings there.
- **Lighthouse** was not re-measured in this phase; the Phase 8 figures stand (phone 93 and 100, desktop 100 and 100 for performance and accessibility).

Not verified:

- **Anything on a real server.** A real Let's Encrypt certificate and its renewal, real email delivery to a real inbox, MySQL being unreachable from the internet through a provider's firewall, and Lighthouse on the public address. The acceptance criteria "reachable only over HTTPS with a valid certificate", "emails arrive at a real inbox" and "a fresh server can be deployed by following the guide alone" are therefore not met yet. The certificate script was read through but has never run against Let's Encrypt.
- **A manual pass on a real phone and tablet.** Phone and tablet widths were tested in desktop browsers only.
- **Real Google sign-in**, as before. The Content-Security-Policy entries for Google follow Google's documentation and have not been tried against the live service.
- **The legal texts** have not been reviewed by a lawyer.

Problems found and fixed in this phase:

| Problem | Fix |
|---|---|
| **Account takeover.** After Google proved who owned an unverified account, the earlier registrant's access token still worked for up to 15 minutes, long enough to set a new password on the account without being asked for a current one | A session counter on each account, copied into every access token; ending sessions raises it and older tokens are refused at once (migration V6). Found by the independent review; SECURITY_REVIEW.md finding 1 |
| The same 15-minute window existed after a password reset or change | The same fix |
| Started without a profile, the application ran with development settings: a published signing secret, sample accounts, public API documentation | There is no default profile; `mvn spring-boot:run` selects `dev`, the Docker image sets `prod` |
| With an email setting missing in production, the application started anyway and verification emails silently failed | A start-up check names what is missing and stops |
| No Content-Security-Policy or HSTS was being sent, although the architecture document said so | Nginx sets them on pages, the API on its responses |
| "Forgot password" took longer for an address with an account than for one without | Emails are sent from a separate thread |
| The verification email repeated a name typed by whoever registered, to an address they need not own | It carries no user-chosen text |
| npm 10 could not install the patched Vitest at all (a crash in its dependency resolver) | The lockfile was produced with npm 11; installing from it works with both |
| The production and development Compose files would have shared a project name, and so a database volume, on one machine | The production stack is named `barabar-prod` |

Decisions made while building:

| Topic | Decision |
|---|---|
| Where the headers are set | Nginx for the web app's pages and files; the backend for API responses, so the API is covered however it is reached. Nginx adds only HSTS to API responses, so no header is sent twice |
| `style-src 'unsafe-inline'` | Kept, for the dialog library's injected styles. Scripts stay strict: own files and Google's sign-in script only |
| HSTS | One year, without `includeSubDomains` or `preload`, since the domain may have other uses |
| Certificates | Let's Encrypt through a certbot container using the webroot challenge. Nginx starts with a self-signed stand-in so that it can answer the challenge for the real one |
| Trusted proxy | The Nginx container has a fixed address on the Compose network and `TRUSTED_PROXIES` is exactly that address, not the network's range |
| Backups | A sidecar container, nightly, 30 days kept, files readable by root only. Copying them off the server is left to the operator and described in the guide |
| Restore test | `restore.sh check` restores into a scratch database and compares, without touching live data, so it can be run routinely |
| Password change | Ends the changing browser's own access token as well; the web app renews through the new cookie on its next request |
| Node version for development | Left at whatever is installed (23 on the development machine works, with an install-time warning). CI uses Node 24. Installing a different Node on a developer's machine is theirs to do |
| Review findings accepted rather than fixed | Listed with reasons in SECURITY_REVIEW.md section 2 |

### Phase 9 public deployment (2026-12-01)

Barabar is on the public internet at https://barabar.live.

| What | Where |
|---|---|
| Server | Azure for Students, one `Standard_B2als_v2` VM (2 vCPUs, 4 GB), Ubuntu 24.04, region India South Central. The subscription allows only five regions; Central India was refused |
| Domain | `barabar.live`, registered at Name.com through the GitHub Student Developer Pack, free for the first year. An A record points at the VM's static address |
| Email | Brevo's SMTP relay, sending as `no-reply@barabar.live`, since 2026-12-02 (the project's Gmail account for the first day). The domain carries Brevo's DKIM and DMARC records; mail to `no-reply@barabar.live` is forwarded to the project's Gmail inbox by Name.com |
| Certificate | Let's Encrypt, issued by `deploy/issue-certificate.sh`, valid to 2027-03-01 |

Verified on the live site:

- **`deploy/smoke-test.sh https://barabar.live`:** all 33 checks pass, including "the certificate is valid and trusted".
- **Ports:** 3306 and 8080 do not answer from outside; only 22, 80 and 443 are open in Azure's firewall, and SSH accepts a key only.
- **Services:** MySQL, backend and web report healthy; the backend log has no errors after start-up.
- **Backup and restore:** a dump taken with `backup.sh once` is readable by root only and passes `restore.sh check` (13 tables, 6 migrations).
- **Real email:** a new account registered with an outside address received the verification email and its link worked. **It arrived in the spam folder.**

Not verified, or not done:

- **Email through Brevo (2026-12-02):** after the switch, the password-reset email on the live site arrived in the inbox of an outside address, not the spam folder (one message, one mail provider). Brevo first refused the server with "Unauthorized IP address"; the server's address had to be added under Security, Authorized IPs in the Brevo account.
- **Lighthouse on the public address (2026-12-02,** Lighthouse 13.6.0, headless Chrome, landing page, one run each, from a computer in India): phone, performance 99, accessibility 100, best practices 92, SEO 100 (first paint 0.8 s, largest paint 0.8 s, 140 ms blocked, no layout shift); desktop, performance 100, accessibility 100, best practices 92, SEO 100. The acceptance criterion of at least 90 for performance and accessibility is met. Best practices loses points for two things: the expected 401 from the session check for a signed-out visitor, logged by the browser as a console error, and one Content-Security-Policy issue that Lighthouse reports without detail and that does not appear in a real browser's console on the same page.
- **A pass on a real phone and tablet**, real Google sign-in (no client ID is set, so the button is off), and a legal review of the Privacy and Terms texts: unchanged from the notes above.
- **Certificate renewal** is automatic by design but has not yet happened once.
- **Backups stay on the server.** Nothing copies them elsewhere yet.
- The guide was not followed by someone new to it, so "a fresh server can be deployed by following the guide alone" is not proven.

Problem found during the deployment:

| Problem | Fix |
|---|---|
| `deploy/issue-certificate.sh` ran `.env` as a shell script, so the sender format the example file itself suggested, `MAIL_FROM=Barabar <...>`, was a syntax error and no certificate was requested | The script now reads the two settings it needs the way Compose does, and the example quotes the value. The rehearsal had not caught this because it uses its own settings file and a self-signed certificate |

Running costs: the VM is about $18 a month from a $100 student credit, so roughly four to five months. The domain renews at full price after the first year unless auto-renew is switched off.

---

## Suggested team split

| Track | Phases 1 to 3 | Phases 4 to 6 | Phases 7 to 9 |
|---|---|---|---|
| Backend A | Project setup, auth | Split engine, expenses | Recurring job, deletion |
| Backend B | Circles, members, invitations | Balances, settlements, overview | Insights, export, security review |
| Frontend A | Design system, shell, auth pages | Expense dialog and lists | Insights, account |
| Frontend B | Circle and member screens, Join | Balances, settle up, overview, activity | Landing, end-to-end tests |

The API specification is the contract between tracks. Any change to it is made in the document first.
