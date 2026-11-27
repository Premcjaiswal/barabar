# REST API Specification

Base path: `/api/v1`. All bodies are JSON (`application/json`) unless stated. Field names are camelCase.

## 1. Conventions

### 1.1 Authentication
- Protected endpoints need `Authorization: Bearer <accessToken>`.
- **Public** endpoints are marked. Everything else requires a valid access token.
- "Member" means the caller is an active member of the circle in the path. "Admin" means an active member with role `ADMIN`.
- A caller who is not a member of the circle receives `404 NOT_FOUND` for every circle-scoped endpoint.
- Every member id in a request body must belong to the circle in the path. An id from another circle is rejected with `400` (`VALIDATION_FAILED`, or `SPLIT_INVALID` for participants) exactly as a non-existent id would be.
- The operational endpoints in section 12 sit outside `/api/v1`.

### 1.2 Data formats
| Kind | Format |
|---|---|
| Money | integer paise in fields ending `Minor`, for example `"amountMinor": 120000` for ₹1,200.00 |
| Dates | `YYYY-MM-DD` |
| Timestamps | ISO 8601 UTC, for example `2026-11-25T10:28:01Z` |
| Percentages | integer basis points, `3333` = 33.33% |
| Share weights | integer hundredths, `150` = 1.5 shares |
| Ids | integers |

### 1.3 Pagination
Query: `page` (0-based, default 0), `size` (default 20, max 100).
```json
{ "items": [], "page": 0, "size": 20, "totalItems": 57, "totalPages": 3 }
```
Activity feeds use a cursor instead: `before` (an activity id) and `limit`; the response carries `nextBefore` or null.

### 1.4 Write safety headers
- `Idempotency-Key: <uuid>` is required on `POST` for expenses and settlements, and must be a UUID. A repeat of the same key in the same circle returns the original resource with `200`, whatever the repeated body contains.
- Updates to expenses, circles and recurring templates include the `version` last read. A stale version returns `409`.

### 1.5 Errors
Every error uses `application/problem+json`:
```json
{
  "type": "about:blank",
  "title": "Validation failed",
  "status": 400,
  "code": "VALIDATION_FAILED",
  "detail": "One or more fields are invalid.",
  "fieldErrors": [ { "field": "amountMinor", "message": "must be at least 1" } ],
  "requestId": "b1f0c2e4"
}
```

| Status | Code | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Field or body validation failed; `fieldErrors` is present |
| 400 | `SPLIT_INVALID` | Split inputs do not add up or contain an inactive member |
| 400 | `IDEMPOTENCY_KEY_REQUIRED` | Header missing on a POST that needs it |
| 401 | `UNAUTHENTICATED` | Missing, expired or invalid access token |
| 401 | `INVALID_CREDENTIALS` | Wrong email or password |
| 401 | `REFRESH_INVALID` | Refresh cookie missing, expired, revoked or reused |
| 403 | `FORBIDDEN` | Authenticated but lacking the role or ownership |
| 404 | `NOT_FOUND` | Resource does not exist or the caller may not know it exists |
| 404 | `GOOGLE_SIGN_IN_DISABLED` | `/auth/google` called on a server with no Google client ID configured |
| 409 | `EMAIL_TAKEN` | Registration with an existing email |
| 409 | `CONFLICT_STALE_VERSION` | Optimistic lock failure |
| 409 | `BALANCE_NOT_ZERO` | Leaving or removing a member who is not settled |
| 409 | `LAST_ADMIN` | The action would leave the circle without an admin |
| 409 | `ALREADY_MEMBER` | Accepting an invite to a circle the user is already in |
| 409 | `MEMBER_LIMIT_REACHED` | More than 50 active members |
| 410 | `INVITATION_UNUSABLE` | Invite expired, revoked or already accepted |
| 410 | `TOKEN_UNUSABLE` | Verification or reset token expired or used |
| 429 | `RATE_LIMITED` | Too many requests; `Retry-After` header set |
| 500 | `INTERNAL_ERROR` | Unexpected failure; no internals exposed |

### 1.6 Shared response shapes

```json
// User
{ "id": 12, "name": "Asha Rao", "email": "asha@example.com", "emailVerified": true,
  "phone": null, "hasPassword": true, "googleLinked": false, "createdAt": "..." }

// Member (emails are never included)
{ "id": 31, "displayName": "Rohit", "role": "MEMBER", "status": "ACTIVE",
  "hasAccount": false, "accountDeleted": false, "isYou": false, "invitePending": true, "joinedAt": "..." }

// CircleSummary
{ "id": 5, "name": "Goa 2026", "description": "Four days by the sea", "icon": "sun",
  "currency": "INR", "simplifyDebts": true, "memberCount": 4,
  "members": [ { "id": 31, "displayName": "Rohit" } ],
  "yourNetMinor": 1408500, "yourRole": "ADMIN", "version": 3 }

// Expense
{ "id": 88, "circleId": 5, "circleName": "Goa 2026", "description": "Dinner", "amountMinor": 480000,
  "paidBy": { "id": 30, "displayName": "Asha" }, "category": "FOOD",
  "expenseDate": "2026-11-25", "note": null, "splitType": "EQUAL",
  "splits": [ { "memberId": 30, "displayName": "Asha", "shareMinor": 120000, "splitValue": null } ],
  "yourShareMinor": 120000, "yourNetMinor": 360000,
  "recurringId": null, "createdBy": { "id": 30, "displayName": "Asha" },
  "canEdit": true, "version": 0, "createdAt": "...", "updatedAt": "...", "deletedAt": null }
```
`accountDeleted` on a member is true when the person behind the row has deleted their account; `hasAccount` is then false, the row is named "Deleted user", it cannot be invited or made admin, and an admin can remove it once it is settled.

`yourNetMinor` on an expense is what the caller lent (positive) or borrowed (negative) through it.

## 2. Auth

All endpoints in this section are **public** unless noted. Successful sign-in responses set the refresh cookie and return:
```json
{ "accessToken": "eyJ...", "expiresIn": 900, "user": { } }
```

| Method | Path | Body | Success | Errors |
|---|---|---|---|---|
| POST | `/auth/register` | `{ name, email, password }` | 201 sign-in response; sends a verification email | 400, 409 `EMAIL_TAKEN`, 429 |
| POST | `/auth/login` | `{ email, password }` | 200 sign-in response | 400, 401 `INVALID_CREDENTIALS`, 429 |
| POST | `/auth/google` | `{ credential }` (Google ID token) | 200 sign-in response; creates or links the account | 400, 401 `INVALID_CREDENTIALS`, 404 `GOOGLE_SIGN_IN_DISABLED` |
| POST | `/auth/refresh` | none (cookie) | 200 sign-in response; rotates the cookie | 401 `REFRESH_INVALID` |
| POST | `/auth/logout` | none (cookie) | 204; revokes the token family, clears the cookie | none |
| POST | `/auth/verify-email` | `{ token }` | 204 | 410 `TOKEN_UNUSABLE` |
| POST | `/auth/resend-verification` | none; **requires auth** | 202 | 429 |
| POST | `/auth/forgot-password` | `{ email }` | 202 always, whether or not the email exists | 400, 429 |
| POST | `/auth/reset-password` | `{ token, newPassword }` | 204; revokes all sessions and marks the email as verified. A rejected password (400) does not use up the token | 400, 410 `TOKEN_UNUSABLE` |
| GET | `/config` | none | 200 `{ "googleClientId": "..." }`, or `{ "googleClientId": null }` when Google sign-in is not configured | none |

Validation: `name` 1 to 80 characters after trimming; `email` valid and at most 254 characters, compared case-insensitively; `password` 10 to 72 characters and not in the common-password list. `/auth/refresh` and `/auth/logout` also require the `X-Requested-With: XMLHttpRequest` header and a matching `Origin`; without them the answer is `403 FORBIDDEN`. `email` and `name` are trimmed before validation; passwords are never altered.

The refresh cookie is named `barabar_refresh`. Emailed links carry their token in the URL fragment: `/verify-email#t=<token>` and `/reset-password#t=<token>`.

## 3. Current user

| Method | Path | Body | Success | Errors |
|---|---|---|---|---|
| GET | `/me` | | 200 User | |
| PATCH | `/me` | `{ name?, phone? }` | 200 User. A field left out is unchanged; an empty `phone` removes it | 400 |
| POST | `/me/password` | `{ currentPassword?, newPassword }` | 204, with a new refresh cookie. Every session is ended at once, the access token that made this request included: the next request with it gets `401 UNAUTHENTICATED`, and the client renews through the new cookie. `currentPassword` is required when the account has a password | 400, 401 `INVALID_CREDENTIALS`, 429 |
| GET | `/me/deletion-preview` | | 200 `{ "outstanding": [ { circleId, circleName, yourNetMinor } ], "circlesToBeDeleted": [ { id, name } ], "adminTransfers": [ { circleId, circleName, newAdminName } ] }` | |
| DELETE | `/me` | `{ password? , confirm: "DELETE" }` | 204; account anonymised, cookie cleared. Password required when the account has one | 400, 401 `INVALID_CREDENTIALS`, 429 |
| GET | `/me/export.csv` | | 200 `text/csv` attachment (section 11) | |

`name`: 1 to 80 characters after trimming. It does not change the name the person already has inside a circle. `phone`: optional, E.164 format (`+919876543210`); spaces, dashes and brackets are removed before it is checked.

The deletion preview lists, among the caller's live circles: `outstanding`, those where their balance is not zero (positive: owed to them); `circlesToBeDeleted`, those where they are the only admin and no other active member has an account; and `adminTransfers`, those where they are the only admin and the role passes to the longest-standing active member with an account. Deleting does exactly what the preview says, and is described in DATABASE_SCHEMA.md section 4. A wrong password on either endpoint is `401 INVALID_CREDENTIALS`, never `UNAUTHENTICATED`, so the web app does not mistake it for a lost session. Both endpoints share a limit of 5 attempts a minute per account. After deletion, every access token of the account is refused at once.

## 4. Circles

| Method | Path | Access | Body | Success | Errors |
|---|---|---|---|---|---|
| GET | `/circles` | auth | | 200 `{ "items": [CircleSummary] }` (all of the caller's live circles) | |
| POST | `/circles` | auth | `{ name, description?, icon }` | 201 CircleSummary; the caller becomes its admin | 400 |
| GET | `/circles/{circleId}` | member | | 200 CircleSummary plus `"members": [Member]` in full (departed members included, flagged by `status`) and `"yourMemberId"` | 404 |
| PATCH | `/circles/{circleId}` | admin | `{ name?, description?, icon?, simplifyDebts?, version }` | 200 CircleSummary | 400, 403, 409 stale |
| DELETE | `/circles/{circleId}` | admin | `{ confirmName }` | 204 | 400 when the name does not match, 403 |

Validation: `name` 1 to 60 characters; `description` up to 200; `icon` one of `sun`, `home`, `plate`, `plane`, `heart`, `spark`, `cart`, `ticket`.

## 5. Members and invitations

| Method | Path | Access | Body | Success | Errors |
|---|---|---|---|---|---|
| GET | `/circles/{circleId}/members` | member | | 200 `{ "items": [Member] }`, including departed members flagged by status | |
| POST | `/circles/{circleId}/members` | member | `{ displayName }` | 201 Member (a placeholder with no account) | 400, 409 `MEMBER_LIMIT_REACHED` |
| PATCH | `/circles/{circleId}/members/{memberId}` | admin, or the member for their own `displayName` | `{ displayName?, role? }` | 200 Member | 400, 403, 409 `LAST_ADMIN` |
| DELETE | `/circles/{circleId}/members/{memberId}` | admin, or the member themself (leave) | | 204 | 403, 409 `BALANCE_NOT_ZERO`, 409 `LAST_ADMIN` |
| POST | `/circles/{circleId}/members/{memberId}/invitation` | member | | 201 `{ "inviteUrl": "https://app/join#t=<token>", "expiresAt": "..." }`. Replaces any earlier link for this member | 400 when the member already has an account |
| DELETE | `/circles/{circleId}/members/{memberId}/invitation` | member | | 204 | |
| POST | `/invitations/preview` | **public** | `{ token }` | 200 `{ "circleName": "Goa 2026", "invitedName": "Rohit", "invitedBy": "Asha", "memberCount": 4 }` | 410 `INVITATION_UNUSABLE`, 429 |
| POST | `/invitations/accept` | auth | `{ token }` | 200 `{ "circleId": 5 }`; the placeholder is linked to the caller | 409 `ALREADY_MEMBER`, 410, 429 |

Rules: `displayName` 1 to 80 characters, unique among active members of the circle (case-insensitive). Only members with an account can be made admin. A person who left a circle can return through a new link; they get their earlier member row back. The raw invite token is returned once, at creation; the server stores only its hash. The token travels in the URL fragment and in request bodies, never in a request path.

## 6. Expenses

| Method | Path | Access | Success | Errors |
|---|---|---|---|---|
| GET | `/circles/{circleId}/expenses` | member | 200 page of Expense | |
| POST | `/circles/{circleId}/expenses` | member | 201 Expense (200 on idempotent repeat) | 400, 400 `SPLIT_INVALID` |
| GET | `/circles/{circleId}/expenses/{expenseId}` | member | 200 Expense | 404 |
| PUT | `/circles/{circleId}/expenses/{expenseId}` | creator or admin | 200 Expense | 400, 403, 409 stale |
| DELETE | `/circles/{circleId}/expenses/{expenseId}` | creator or admin | 204 (soft delete) | 403 |
| POST | `/circles/{circleId}/expenses/{expenseId}/restore` | creator or admin | 200 Expense | 403, 400 `SPLIT_INVALID` if a participant has since left |
| GET | `/expenses` | auth | 200 page of Expense across all the caller's circles | |

List filters (both list endpoints): `q` (description contains, up to 60 characters), `category`, `paidByMemberId` (circle list only), `from`, `to` (expense date range), `includeDeleted` (default false), `page`, `size`. Sorted by `expenseDate` then `id`, newest first. `q` is matched literally and without regard to case (`%` and `_` are ordinary characters); a blank `q` does not filter; `from` and `to` are both included. A `q` over 60 characters, a `to` before `from`, or an unknown `category` is a `400` naming the field. `GET /expenses` covers only circles the caller is an active member of and that are not deleted; for each expense, `yourShareMinor`, `yourNetMinor` and `canEdit` are worked out from the caller's membership of that expense's own circle.

Create and update body:
```json
{
  "description": "Dinner at the shack",
  "amountMinor": 480000,
  "paidByMemberId": 30,
  "category": "FOOD",
  "expenseDate": "2026-11-25",
  "note": "Includes dessert",
  "splitType": "PERCENT",
  "participants": [
    { "memberId": 30, "value": 5000 },
    { "memberId": 31, "value": 3000 },
    { "memberId": 32, "value": 2000 }
  ],
  "version": 0
}
```
`version` is required on `PUT` only. The server computes every `shareMinor`; the client never sends shares, and any it does send are ignored. A participant whose computed share is zero is not stored.

Validation:

| Field | Rule |
|---|---|
| description | 1 to 120 characters after trimming |
| amountMinor | 1 to 10,000,000,000 |
| paidByMemberId | an active member of the circle |
| category | `FOOD`, `TRAVEL`, `HOME`, `SHOPPING`, `ENTERTAINMENT`, `OTHER` |
| expenseDate | not more than 1 day in the future, not before 2000-01-01 |
| note | up to 500 characters |
| participants | 1 to 50, no duplicate members, all active members of the circle |
| `value` for `EQUAL` | must be absent or null |
| `value` for `EXACT` | paise >= 0; values sum to `amountMinor`; at least one > 0 |
| `value` for `PERCENT` | basis points 0 to 10000; values sum to 10000 |
| `value` for `SHARES` | 1 to 1,000,000 |

## 7. Balances and settlements

### GET `/circles/{circleId}/balances` (member)
```json
{
  "currency": "INR",
  "simplifyDebts": true,
  "mode": "SIMPLIFIED",
  "members": [
    { "memberId": 30, "displayName": "Asha", "netMinor": 1408500, "active": true },
    { "memberId": 31, "displayName": "Rohit", "netMinor": -671500, "active": true }
  ],
  "debts": [
    { "from": { "id": 31, "displayName": "Rohit" }, "to": { "id": 30, "displayName": "Asha" },
      "amountMinor": 671500, "involvesYou": true }
  ],
  "yourNetMinor": 1408500
}
```
`debts` holds the simplified payments when `simplifyDebts` is true and the pairwise debts otherwise. The optional query `mode=simplified|pairwise` overrides the circle setting for one request so the UI can compare both; any other value is a `400` on `mode`. `mode` in the response says which was used (`SIMPLIFIED` or `PAIRWISE`), while `simplifyDebts` always reports the circle's own setting. `members` lists every active member, plus anyone who has left but still has a non-zero balance (`active: false`). Net balances are the same in both modes and always add up to zero. Simplified debts come in the order the algorithm produces them; pairwise debts are sorted largest first.

### Settlements

| Method | Path | Access | Body | Success | Errors |
|---|---|---|---|---|---|
| GET | `/circles/{circleId}/settlements` | member | | 200 page of Settlement | |
| POST | `/circles/{circleId}/settlements` | payer, receiver, or admin | `{ fromMemberId, toMemberId, amountMinor, settledOn, note? }` | 201 Settlement (200 on repeat) | 400, 403 |
| DELETE | `/circles/{circleId}/settlements/{settlementId}` | creator or admin | | 204 (soft delete) | 403, 404 |
| POST | `/circles/{circleId}/settlements/{settlementId}/restore` | creator or admin | | 200 Settlement | 403, 404 if it is not deleted |

```json
// Settlement
{ "id": 14, "circleId": 5, "from": { "id": 31, "displayName": "Rohit" },
  "to": { "id": 30, "displayName": "Asha" }, "amountMinor": 671500,
  "settledOn": "2026-11-26", "note": "UPI", "createdBy": { "id": 31, "displayName": "Rohit" },
  "canDelete": true, "createdAt": "..." }
```
Validation: the two members differ and both belong to the circle (someone who has left may be named, so a balance they left behind can be cleared); `amountMinor` 1 to 10,000,000,000; `settledOn` from 2000-01-01 and not more than 1 day in the future (the same allowance as `expenseDate`); `note` up to 200 characters. A member who is neither the payer nor the receiver, and not an admin, gets `403`. The list is newest first (`settledOn`, then id), holds only settlements that are not deleted, and takes `page` and `size` like other lists. Settlements cannot be edited.

## 8. Recurring expenses

| Method | Path | Access | Success | Errors |
|---|---|---|---|---|
| GET | `/circles/{circleId}/recurring` | member | 200 `{ "items": [Recurring] }` | |
| POST | `/circles/{circleId}/recurring` | member | 201 Recurring | 400, 400 `SPLIT_INVALID` |
| PUT | `/circles/{circleId}/recurring/{recurringId}` | creator or admin | 200 Recurring | 400, 403, 409 stale |
| POST | `/circles/{circleId}/recurring/{recurringId}/pause` | creator or admin | 200 Recurring | 403 |
| POST | `/circles/{circleId}/recurring/{recurringId}/resume` | creator or admin | 200 Recurring; `nextRunDate` moves to the next occurrence on or after today | 400 `SPLIT_INVALID` if a participant has left |
| DELETE | `/circles/{circleId}/recurring/{recurringId}` | creator or admin | 204; past expenses are kept | 403 |

Body: the expense fields (without `expenseDate`) plus `{ "frequency": "WEEKLY" | "MONTHLY", "startDate": "2026-12-01", "endDate": null }`. `startDate` is required when creating and may be today or later; if it is today the first expense is created immediately. `endDate`, when given, is on or after `startDate`. On `PUT`, `version` is required and `startDate` is ignored: a template keeps its dates, and the change applies from the next occurrence. The split is validated when the template is saved, with the same rules as an expense. `pause` and `resume` do nothing, and succeed, when the template is already in that state. Resuming skips occurrences missed while paused. Deleting is permanent; expenses already created are kept and their `recurringId` becomes null.

```json
// Recurring
{ "id": 3, "description": "Rent", "amountMinor": 4000000, "paidBy": { }, "category": "HOME",
  "splitType": "EQUAL", "participants": [ { "memberId": 30, "value": null } ],
  "frequency": "MONTHLY", "startDate": "2026-12-01", "endDate": null,
  "nextRunDate": "2027-01-01", "status": "ACTIVE", "needsAttention": false,
  "createdBy": { }, "note": null, "canEdit": true, "version": 1 }
```

## 9. Activity

| Method | Path | Access | Success |
|---|---|---|---|
| GET | `/circles/{circleId}/activity?before=&limit=` | member | 200 `{ "items": [Activity], "nextBefore": 410 }` |
| GET | `/activity?before=&limit=` | auth | Same shape, across all the caller's circles |

```json
// Activity
{ "id": 421, "circleId": 5, "circleName": "Goa 2026", "type": "EXPENSE_ADDED",
  "actor": { "id": 30, "displayName": "Asha", "isYou": true },
  "entityType": "EXPENSE", "entityId": 88,
  "details": { "description": "Dinner", "amountMinor": 480000 },
  "canRestore": false, "createdAt": "..." }
```
`limit` defaults to 30, maximum 100 (larger values are clamped). Entries come newest first; pass the `nextBefore` of one response as `before` in the next, and stop when it is null. `canRestore` is true on the newest `EXPENSE_DELETED` or `SETTLEMENT_DELETED` entry of something that is still deleted and that the caller may restore (its creator, or an admin of the circle); the client then calls that expense's or settlement's own restore endpoint using `circleId` and `entityId`. `circleName` is the circle's current name, while `details` is the snapshot saved when the event happened. `actor` is null for something the system did. The combined feed covers only circles the caller is an active member of and that are not deleted.

## 10. Overview and insights

### GET `/overview` (auth)
```json
{
  "owedToYouMinor": 1618500,
  "youOweMinor": 161250,
  "yourShareThisMonthMinor": 937750,
  "month": "2026-11",
  "circles": [ CircleSummary ],
  "recentExpenses": [ Expense ]
}
```
`owedToYouMinor` is the sum of the caller's positive net balances across circles; `youOweMinor` is the sum of the negative ones as a positive number. `recentExpenses` holds the 5 newest across the caller's circles. `yourShareThisMonthMinor` is the sum of the caller's own shares of expenses dated in the current month (Indian time) that are not deleted, in circles they are still in; `month` names that month as `YYYY-MM`. The two totals are never netted against each other.

`status` is `ACTIVE`, `PAUSED` or `ENDED`. `needsAttention` is true when the system paused the template because its payer or a participant is no longer in the circle; it clears when the template is edited so that everyone in it is a member again. `participants` carry `memberId`, `displayName` and the entered `value`. An expense created from a template carries that template's id as `recurringId`.

### GET `/insights?from=&to=&circleId=` (auth)
Defaults: `to` is today, and `from` is the first day of the month five months before `to`. The range may not exceed 24 months, and `to` may not be before `from` (`400` on `to`). A `circleId` the caller is not an active member of is a `404`.
```json
{
  "from": "2026-06-01", "to": "2026-11-25",
  "totalShareMinor": 937750,
  "byCategory": [ { "category": "TRAVEL", "shareMinor": 520000, "basisPoints": 5545 } ],
  "byMonth":    [ { "month": "2026-11", "shareMinor": 937750 } ],
  "byCircle":   [ { "circleId": 5, "circleName": "Goa 2026", "shareMinor": 671500 } ]
}
```
Figures are the caller's own shares by expense date. Settlements and deleted expenses are excluded. `byCategory` lists all six categories and its basis points sum to 10000 (largest-remainder rounding) when the total is above zero. `byCategory` is sorted largest first. `byMonth` includes months with zero. `byCircle` lists only circles with something in the range, largest first. Only circles the caller is still an active member of count.

## 11. CSV export

`GET /me/export.csv` returns UTF-8 with a byte-order mark, one row per expense split and one per settlement in the caller's circles, with this header:

```
type,circle,date,description,category,paid_by,amount_minor,member,share_minor,split_type,note,recorded_at
```
`type` is `EXPENSE` or `SETTLEMENT`. For settlements, `paid_by` is the payer, `member` the receiver and `share_minor` equals `amount_minor`. Text cells (circle, description, names, note) that begin with `=`, `+`, `-`, `@`, a tab or a carriage return are prefixed with an apostrophe, then quoted in the usual CSV way if they contain a comma, a quote or a line break. Lines end with CRLF. Deleted expenses and settlements, deleted circles and circles the caller has left are not included. Sent with `Content-Disposition: attachment`, filename `barabar-export-YYYY-MM-DD.csv`, and `Cache-Control: no-store`.

## 12. Operational endpoints

| Method | Path | Access | Purpose |
|---|---|---|---|
| GET | `/actuator/health` | **public** | Liveness for the container and uptime checks; returns status only, no component details |
| GET | `/v3/api-docs`, `/swagger-ui` | dev profile only | Generated OpenAPI documentation |
