# Barabar: project report material

Facts and figures for the written project report and the presentation, gathered in one place. Everything here can be checked against the repository; the file or command to check it with is given where that helps.

## 1. In one paragraph

Barabar ("equal" in Hindi) is a web application for groups that spend money together: flatmates, friends on a trip, a regular dinner table. Members record shared expenses in a "circle"; the application works out each person's balance and the fewest payments that settle everyone. It handles the cases simple calculators get wrong: amounts that do not divide evenly, people who have not signed up yet, people who leave, expenses that repeat, and two people editing at the same moment. It is a complete product with accounts, email verification, privacy controls and a public deployment set-up, not a prototype.

## 2. Problem and objectives

Splitting shared costs by hand goes wrong in predictable ways: rounding leaves a rupee unaccounted for, nobody remembers who paid for what, and settling up takes more payments than it needs to.

Objectives set at the start (PROJECT_PLAN.md):

1. Record shared expenses with four ways of splitting, with shares that always add up exactly.
2. Show who owes whom, with the fewest payments needed to settle.
3. Let a group start using it before everyone has an account.
4. Keep each group's data private to its members.
5. Be usable on a phone, with a keyboard, and by screen-reader users.
6. Be deployable to the public internet by following a written guide.

## 3. Technology

| Layer | Choice | Why |
|---|---|---|
| Frontend | React 19, TypeScript, Vite, Tailwind CSS, TanStack Query, React Router | Typed components; server state cached and refreshed in one place |
| Backend | Java 21, Spring Boot 4, Spring Security, Spring Data JPA | The stack fixed for the project; mature security and transaction support |
| Database | MySQL 8, schema managed by Flyway migrations | Relational integrity for money: foreign keys, CHECK constraints, row locks |
| Authentication | Short-lived JWT access tokens, rotating refresh tokens in an HttpOnly cookie, optional Google sign-in | No session state on the server; a stolen refresh token is detected on reuse |
| Tests | JUnit 5 with a real MySQL (Testcontainers), Vitest, Playwright with axe | Integration tests run against the same database engine as production |
| Deployment | Docker Compose: Nginx, the backend, MySQL; Let's Encrypt for HTTPS | One small server is enough; the whole stack is described in one file |

## 4. Design decisions worth explaining

| Decision | Reason |
|---|---|
| **Money is stored as whole paise (integers), never as decimals or floating point** | `0.1 + 0.2` is not `0.3` in floating point. With integers, sums are exact and "the shares add up to the total" can be enforced by the database |
| **Largest-remainder rounding** | ₹100 between three people is 33.33, 33.33, 33.34: everyone gets their share rounded down and the leftover paise are handed out one each. The total is always exact (ARCHITECTURE.md 5.2) |
| **A balance is never stored** | Balances are computed from expenses and payments on every request. There is no second copy that could disagree with the ledger |
| **The same split and debt rules run on the server and in the browser, proved equal by shared test vectors** | The browser shows a live preview; the server is the authority. Both implementations must produce identical output for the same recorded cases, so they cannot drift apart |
| **Members can be placeholders** | A person is added by name and can claim that name later through an invite link. The group does not have to wait for everyone to sign up |
| **Every change to a circle's ledger takes a row lock on the circle first** | Two requests changing the same circle run one after the other, so "remove a member" cannot interleave with "add an expense that includes them" |
| **Outsiders get "not found", not "forbidden"** | A person who is not in a circle cannot tell whether it exists |
| **Debt simplification** | Net balances are settled greedily, largest debtor to largest creditor, giving at most n − 1 payments for n people (ARCHITECTURE.md 5.6) |
| **Deleting an account erases the person, not the group's history** | Their name, email and phone are erased at once; their rows stay as "Deleted user" so nobody else's balance changes |

## 5. What was built, phase by phase

| Phase | Delivered |
|---|---|
| 0 | Planning: project plan, architecture, database schema, API specification, UI specification, roadmap |
| 1 | Project skeleton, design system, CI |
| 2 | Accounts: registration, email verification, log-in, password reset, optional Google sign-in, rate limits |
| 3 | Circles, members, placeholders, invite links, roles |
| 4 | Expenses with the four split types; the split engine |
| 5 | Balances, debt simplification, settling up |
| 6 | Overview, activity timeline with undo, search across circles |
| 7 | Insights, CSV export, repeating expenses |
| 8 | Account page, account deletion, Privacy and Terms, landing page with a live example |
| 9 | Security hardening, purge jobs, backups, production Docker set-up, deployment guide, full test suite in CI |

DEVELOPMENT_ROADMAP.md has the detailed notes for each phase, including what was verified and what was not.

## 6. Size

Counted on 2026-11-27. To recount: `git ls-files | grep -c .` and the commands in the table.

| Measure | Figure | How to check |
|---|---|---|
| REST endpoints | 51 | `AuthorizationMatrixTest` lists every one and fails if the list is incomplete |
| Database tables | 12, in 6 migrations | `backend/src/main/resources/db/migration/` |
| Backend tests | 466 | `mvn verify` in `backend/` |
| Frontend unit and component tests | 352 | `npm test` in `frontend/` |
| Browser tests (end-to-end and accessibility) | 17 | `npm run e2e` in `frontend/` |
| Outside checks on the production stack | 32, plus 19 in the rehearsal | `deploy/smoke-test.sh`, `deploy/rehearse.sh` |

## 7. Testing approach

- **Against the real database.** Most backend tests start the whole application against MySQL 8 in Docker and call the real API. Rules such as "a member of one circle cannot appear in another circle's expense" are tested both through the API and by trying the forbidden insert directly.
- **Things that happen at the same moment.** Tests run requests in parallel threads: two edits of one expense (exactly one wins), duplicate submissions (one row), a member being removed while an expense that includes them is saved, the repeating-expense job run twice at once, two accounts deleted together.
- **Shared vectors.** The split and debt rules are recorded as JSON cases that both the Java and the TypeScript implementation must reproduce.
- **The authorisation matrix.** Every endpoint, tried by every kind of caller who must be refused.
- **In a real browser.** Playwright drives Chrome and Edge through whole journeys with two users, and scans every page and dialog for accessibility violations.
- **The deployment itself.** CI builds the production images, starts them, and checks from the outside that the site is locked down and works, including sending an email and restoring a backup.

## 8. Measured results

| Measure | Result | Target |
|---|---|---|
| Response time of every circle page with 50 members, 5,000 expenses, 40,000 shares | 10 to 90 ms (median, against MySQL) | under 500 ms |
| Export of all of that as CSV (4.5 MB) | about 340 ms | none set |
| Lighthouse, live site, landing page, phone | Performance 99, Accessibility 100 | at least 90 each |
| Lighthouse, live site, landing page, desktop | Performance 100, Accessibility 100 | at least 90 each |
| Automated accessibility violations, all pages and dialogs | 0 | 0 serious |
| Known advisories in dependencies (`npm audit`) | 0 | 0 high |

Response times are in `backend/target/performance.txt` after a test run (`PerformanceTest`). Lighthouse was measured against https://barabar.live on 2026-12-02, one run each (best practices 92 and SEO 100 in both; DEVELOPMENT_ROADMAP.md has the detail). On a local production build in Phase 8 the phone figure was 93.

## 9. Security summary

SECURITY_REVIEW.md is the full record. In short: default-deny access rules, per-circle membership checks on every route, passwords hashed with BCrypt, tokens stored only as hashes, rate limits on sign-in, HTTPS only with HSTS and a Content-Security-Policy, MySQL and the backend unreachable from the internet. An independent review during Phase 9 found one serious flaw, an account-takeover path through Google sign-in, which was fixed and is now covered by a test that performs the attack.

## 10. Limitations and future work

Stated plainly, because a report should say what was not done:

- One currency (INR). The schema has a currency column, but no conversion.
- No receipts or photos, no comments on expenses, no push or email notifications of new expenses.
- No native mobile app; the web app is responsive.
- One server. There is no load balancing; the rate limiter's counts are held in memory.
- The Privacy and Terms texts have not been reviewed by a lawyer.
- Google sign-in was tested with a stand-in for Google, not a real Google account.
- No external security test has been done.

Natural next steps: multiple currencies, expense comments, reminders to settle up, payment links (UPI deep links), and a second server behind a load balancer with the rate limiter moved to a shared store.

## 11. Where things are

| For | Read |
|---|---|
| What the product does and why | PROJECT_PLAN.md |
| How it is built | ARCHITECTURE.md |
| Tables and constraints | DATABASE_SCHEMA.md |
| Every endpoint | API_SPECIFICATION.md |
| Screens and design language | UI_UX_SPECIFICATION.md |
| What was done when, and how it was verified | DEVELOPMENT_ROADMAP.md |
| Security findings and controls | SECURITY_REVIEW.md |
| Putting it on a server | DEPLOYMENT.md |
| Using it | USER_GUIDE.md |
| Screenshots of every phase | `docs/screenshots/` |
