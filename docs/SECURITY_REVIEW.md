# Security review (Phase 9)

Date: 2026-11-27. Scope: the whole backend, the production configuration, and the parts of the web app that handle sessions, tokens and redirects, read against the OWASP Top 10 (2021) and the security design in ARCHITECTURE.md section 6.

The review was done twice: once as an independent read of the code with no knowledge of how it was built, and once by tests that try the attacks. This document records what was found, what was changed, what was accepted and why, and where each control is tested.

## 1. Findings and what was done

| # | Severity | Finding | Outcome |
|---|---|---|---|
| 1 | High | **Account takeover through Google sign-in.** An attacker registers a victim's address with their own password and keeps the access token alive. When the victim later signs in with Google, the unproven password and the refresh tokens were removed, but the attacker's access token stayed valid for up to 15 minutes. With it, the attacker could set a new password on the now password-less account without being asked for a current one, and end up with a permanent login | **Fixed.** Each account has a session counter that every access token carries a copy of (`users.session_epoch`, migration V6). Ending an account's sessions raises it, and a token with an older number is refused on its next request. This happens when Google proves who owns an unverified account, on password reset, and on password change. It also closes the same 15-minute window after a reset or change. Tests: `GoogleSignInTest.anAccessTokenFromBeforeTheLinkCannotSetAPasswordOnTheAccount`, `SessionEndingTest` |
| 2 | Medium | **Development settings were the fallback.** Started without a profile, the application used the development profile: a signing secret that is published in the repository, sample accounts with a published password, public API documentation, and a session cookie without `Secure` | **Fixed.** There is no default profile. Started without one, the application stops. `mvn spring-boot:run` selects `dev` itself; the Docker image sets `prod`. Test: `ProdProfileTest.itRefusesToStartWithNoProfileAtAll...` |
| 3 | Medium | **No Content-Security-Policy or HSTS**, although the architecture document promised both | **Fixed.** Nginx sets both on everything it serves, with the other headers in section 3; the API sets its own on its responses. Checked by `SecurityHeadersTest`, by `deploy/smoke-test.sh` against the running stack, and by a browser using the site under the policy (`production-stack.spec.ts`) |
| 4 | Medium | **A missing production setting did not always stop the start.** With an email setting missing, the application started and only failed later, when a verification email silently did not go out | **Fixed.** `ProdSettingsCheck` stops the start and names what is missing. It also refuses an `APP_ORIGIN` that is not HTTPS. Test: `ProdProfileTest.itRefusesToStartWhenAnyRequiredSettingIsMissing` |
| 5 | Low | **"Forgot password" could be timed.** The email was sent before the response, so a request for an address with an account took one mail-server round trip longer than one without | **Fixed.** Emails are sent from a separate thread; the response does not wait |
| 6 | Low | **Text chosen by a stranger in email from our domain.** The verification email greeted the recipient with the name typed at registration, so anyone could have a sentence of their choosing sent from Barabar's address to any inbox | **Fixed.** The verification email carries no user-chosen text. (The reset email still uses the name, but it only goes to the account's own address.) |
| 7 | Low | **Mail-server error messages in the log** usually repeat the recipient's address | **Fixed.** Only the kind of failure is logged |
| 8 | Low | The mail password could be sent over an unencrypted connection if the mail server did not offer STARTTLS | **Fixed.** Production requires STARTTLS |
| 9 | Info | `/actuator` listed the endpoints that exist to signed-in callers (only "health") | **Fixed.** The index is off; Nginx also answers 404 for everything under `/actuator/` except the health check |

## 2. Accepted, with reasons

| Topic | Why it stays |
|---|---|
| **Registration says when an address already has an account** (`EMAIL_TAKEN`) | The alternative, pretending to succeed and emailing the owner, makes honest sign-up mistakes confusing. It is limited to 20 attempts an hour per address. Log-in and "forgot password" do not reveal it |
| **Someone can keep a chosen person's password log-in rate-limited** by sending five wrong passwords a minute for their address | This is the price of the limit that stops password guessing, which is the worse harm. Google sign-in and existing sessions are not affected, and the limit clears within a minute of the attempts stopping |
| **Whoever holds a verification link can confirm that address** without being signed in | If an attacker registers a victim's address and the victim clicks "confirm" in an email that says to ignore it if they did not sign up, the attacker's account becomes verified. Requiring a sign-in to verify would break confirming on a different device from the one used to register, which is common. The victim can take the account at any time with "Forgot password", which ends the attacker's sessions at once (finding 1's fix) |
| **Any member, not only an admin, can add people and create invite links** | Intended: PROJECT_PLAN.md gives every member this, as in the products Barabar is modelled on |
| **Two registrations of the same address at the same instant** give one of them a generic error | The database's unique key refuses the second; nothing is created twice |
| **`style-src 'unsafe-inline'` in the page's Content-Security-Policy** | The dialog library adds a `<style>` element while a dialog is open. Scripts are what an XSS needs, and `script-src` allows only the site's own files and Google's sign-in script, with no inline script and no `eval` |
| **HSTS without `includeSubDomains` or `preload`** | The domain may host other things, and preloading is close to irreversible. A deployer who owns the whole domain can add them in `deploy/nginx/transport-headers.conf` |

## 3. Controls, by OWASP category, and where each is tested

| Category | Control | Tested by |
|---|---|---|
| A01 Broken access control | Default deny; every circle route resolves membership through `CircleAccess`; child records are loaded by their own id and the circle's; member ids in request bodies are resolved the same way | `AuthorizationMatrixTest`: every route the application has, tried without a sign-in, with a forged token, by an outsider, by a former member, by a plain member where an admin or the creator is required, and with another circle's ids. The route list is checked against the application's own routing table, so a new endpoint cannot be left out |
| | An outsider cannot tell a circle that exists from one that does not | `AuthorizationMatrixTest.aCircleThatDoesNotExistLooksExactlyLikeOneYouAreNotIn` |
| | Nobody's email address is sent to another member | `AuthorizationMatrixTest.nobodysEmailAddressIsEverSentToAnotherMember` |
| A02 Cryptographic failures | HTTPS only, TLS 1.2 and 1.3, HSTS; passwords hashed with BCrypt (strength 12); tokens are 256-bit random and stored only as SHA-256; access tokens are HS256 with a secret of at least 32 bytes, algorithm pinned | `SecurityUnitTest`, `AuthFlowTest`, `smoke-test.sh` |
| A03 Injection | Parameterised SQL everywhere; sort and filter fields are fixed on the server; CSV cells that could be formulas are neutralised; React escapes output and there is no `dangerouslySetInnerHTML`; CSP as a second line | `InsightAndExportTest`, `production-stack.spec.ts` |
| A04 Insecure design | Shares are computed only on the server; money is integer paise; edits carry a version; creates carry an idempotency key; balances are never stored | `SplitEngineTest`, `DebtVectorsTest`, `ExpenseTest`, `BalanceAndSettlementTest` |
| A05 Security misconfiguration | No default profile; production settings are required; API documentation and sample data exist only in development; actuator exposes health only; only Nginx publishes ports; backend runs as a non-root user | `ProdProfileTest`, `deploy/rehearse.sh` |
| A06 Vulnerable components | `npm audit` reports nothing, and CI fails on a high-severity advisory. Vitest was upgraded from 3.2 to 4.1 to clear three advisories in the test tooling | CI `frontend` job |
| A07 Authentication failures | Generic log-in errors, with the same work done whether or not the account exists; rate limits per address and per account; refresh tokens rotate, and reuse of an old one ends the family; ending sessions is immediate (finding 1); account deletion needs the password | `AuthFlowTest`, `SessionEndingTest`, `AccountTest`, `GoogleSignInTest` |
| A08 Integrity failures | Request bodies bind only to listed fields; the database enforces circle membership with composite foreign keys; migrations are versioned and checked at start | `ExpenseTest`, `BarabarApplicationTests` |
| A09 Logging failures | Request ids on every log line; no passwords, tokens, bodies or email addresses in logs; emails cannot be written to the log in production | `ProdProfileTest.itRefusesToPrintEmailsToTheLogInProduction` |
| A10 SSRF | The only outbound request is to Google's fixed key address; the client's address is never resolved as a name | `ClientAddressTest` |
| Client addresses | `X-Forwarded-For` is believed only from the Nginx container; Nginx overwrites it with the address that connected | `TrustedProxyTest`, `ForwardedAddressTest`, and `rehearse.sh`, which sends 40 sign-in attempts each claiming a different address and checks they are still rate-limited as one |

## 4. Response headers in production

On pages and files of the web app (set by Nginx, `deploy/nginx/security-headers.conf`):

| Header | Value |
|---|---|
| `Strict-Transport-Security` | `max-age=31536000` |
| `Content-Security-Policy` | `default-src 'self'; script-src 'self' https://accounts.google.com/gsi/client; style-src 'self' 'unsafe-inline' https://accounts.google.com/gsi/style; img-src 'self' data:; font-src 'self' data:; connect-src 'self' https://accounts.google.com/gsi/; frame-src https://accounts.google.com/gsi/; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'` |
| `X-Content-Type-Options` | `nosniff` |
| `X-Frame-Options` | `DENY` |
| `Referrer-Policy` | `no-referrer` |
| `Permissions-Policy` | camera, microphone, geolocation, payment, USB and motion sensors all off |
| `Cross-Origin-Opener-Policy` | `same-origin-allow-popups` (Google's sign-in pop-up must be able to answer the page) |

On API responses (set by the backend, plus HSTS from Nginx): `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`, `Cache-Control: no-store`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, `Cross-Origin-Resource-Policy: same-origin`.

## 5. Not covered

- **Real Google sign-in** was exercised with a stand-in for Google's token check, not a real Google account. The CSP entries for Google are taken from Google's published guidance and have not been tried against the live service.
- **No external penetration test** has been done.
- **The legal texts** (Privacy, Terms) have not been reviewed by a lawyer.
- **Denial of service** beyond the rate limits (a large distributed flood) is left to the hosting provider.
