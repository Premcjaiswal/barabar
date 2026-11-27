# Database Schema

MySQL 8.0.16 or later. Engine InnoDB, charset `utf8mb4`, collation `utf8mb4_0900_ai_ci`. The schema is created and changed only through Flyway migrations.

## 1. Conventions

- Primary keys: `BIGINT UNSIGNED AUTO_INCREMENT`.
- Money: `BIGINT` paise, in columns ending `_minor`. No `DECIMAL`, `FLOAT` or `DOUBLE` money columns exist.
- Timestamps: `DATETIME(6)` in UTC. Calendar dates: `DATE`.
- Enumerations: `VARCHAR` with a CHECK constraint, mapped to Java enums by name.
- Soft delete: a nullable `deleted_at`. Application queries filter on `deleted_at IS NULL`.
- Optimistic locking: an `INT version` column where concurrent edits are possible.
- Tokens are never stored in clear text; only their SHA-256 hex digest (`CHAR(64)`).

## 2. Entity relationships

```
users 1 ──< refresh_tokens
users 1 ──< auth_tokens
users 1 ──< circle_members >── 1 circles
circle_members 1 ──< invitations
circles 1 ──< expenses 1 ──< expense_splits >── 1 circle_members
circles 1 ──< settlements        (from_member, to_member -> circle_members)
circles 1 ──< recurring_expenses 1 ──< recurring_expense_splits >── 1 circle_members
recurring_expenses 1 ──< expenses (optional link)
circles 1 ──< activity_logs
```

Key design point: expenses, splits and settlements reference `circle_members`, not `users`. A member row may have no user yet (a placeholder) or may outlive its user (after account deletion).

### 2.1 Cross-circle integrity

A member of one circle must never appear in another circle's transactions. This is enforced in the database with composite foreign keys, and again in the backend.

**Database.** Three parent tables carry an extra unique key so children can reference the pair:

| Table | Extra unique key |
|---|---|
| circle_members | `uq_member_id_circle (id, circle_id)` |
| expenses | `uq_expense_id_circle (id, circle_id)` |
| recurring_expenses | `uq_recurring_id_circle (id, circle_id)` |

Every user-supplied member reference is then a composite foreign key `(member column, circle_id) -> circle_members (id, circle_id)`. The split tables carry their own `circle_id` column for this purpose, tied to their parent by `(expense_id, circle_id) -> expenses (id, circle_id)`, so a split cannot name a circle different from its expense's.

| Child table | Composite keys |
|---|---|
| invitations | `member_id`, `created_by_member_id` |
| expenses | `paid_by_member_id`, `created_by_member_id` |
| expense_splits | `expense_id` (to expenses), `member_id` |
| settlements | `from_member_id`, `to_member_id`, `created_by_member_id` |
| recurring_expenses | `paid_by_member_id`, `created_by_member_id` |
| recurring_expense_splits | `recurring_id` (to recurring_expenses), `member_id` |

Three nullable references stay single-column because a composite key cannot use `ON DELETE SET NULL` when `circle_id` is `NOT NULL`: `expenses.deleted_by_member_id`, `expenses.recurring_id` and `activity_logs.actor_member_id`. None of them is ever taken from a request. The server sets them from the caller's own membership in the path's circle, or from the recurring job's template, inside the same transaction.

**Backend.** Services load every member by `(id, circle_id)` and reject an id that is not in the circle with a `400`, before the database is asked. The `circle_id` on a split row is always copied from its parent, never read from input. The composite keys are the safety net if a code path ever misses that check.

**Tests.** Integration tests submit another circle's member id as payer, participant, settlement payer, settlement receiver and recurring participant, and expect rejection with nothing written. Repository tests insert such rows directly and expect a foreign key violation.

In JPA the composite keys are database constraints only; entities keep ordinary single-id associations.

## 3. Tables

### 3.1 `users`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| name | VARCHAR(80) | no | |
| email | VARCHAR(254) | no | stored lower-case |
| password_hash | VARCHAR(100) | yes | BCrypt; null for Google-only accounts |
| google_sub | VARCHAR(64) | yes | Google subject id |
| email_verified_at | DATETIME(6) | yes | |
| phone | VARCHAR(20) | yes | E.164 |
| status | VARCHAR(10) | no | `ACTIVE`, `DELETED` |
| session_epoch | INT | no | default 0. Every access token carries the value it was issued with; raising it ends all of the account's sessions at once (ARCHITECTURE.md 6.1). Added in V6 |
| created_at, updated_at | DATETIME(6) | no | |
| deleted_at | DATETIME(6) | yes | |

- Unique: `uq_users_email (email)`, `uq_users_google_sub (google_sub)`.
- Check: `status IN ('ACTIVE','DELETED')`.
- Account deletion anonymises the row: `name = 'Deleted user'`, `email = 'deleted-{id}@invalid'`, password, Google id and phone set to null, `status = 'DELETED'`. The row itself is kept so foreign keys stay valid.

### 3.2 `refresh_tokens`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| user_id | BIGINT UNSIGNED | no | FK users, ON DELETE CASCADE |
| token_hash | CHAR(64) | no | |
| family_id | CHAR(36) | no | all rotations of one login share it |
| expires_at | DATETIME(6) | no | |
| revoked_at | DATETIME(6) | yes | |
| created_at | DATETIME(6) | no | |

- Unique: `uq_refresh_token_hash (token_hash)`. Index: `(user_id)`, `(family_id)`.

### 3.3 `auth_tokens` (email verification and password reset)

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| user_id | BIGINT UNSIGNED | no | FK users, ON DELETE CASCADE |
| type | VARCHAR(20) | no | `EMAIL_VERIFY`, `PASSWORD_RESET` |
| token_hash | CHAR(64) | no | |
| expires_at | DATETIME(6) | no | |
| used_at | DATETIME(6) | yes | |
| created_at | DATETIME(6) | no | |

- Unique: `(token_hash)`. Index: `(user_id, type)`.

### 3.4 `circles`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| name | VARCHAR(60) | no | |
| description | VARCHAR(200) | yes | |
| icon | VARCHAR(20) | no | key from a fixed icon set |
| currency | CHAR(3) | no | default `'INR'`; only INR is accepted in version 1 |
| simplify_debts | BOOLEAN | no | default true |
| created_by_user_id | BIGINT UNSIGNED | no | FK users, ON DELETE RESTRICT |
| version | INT | no | default 0 |
| created_at, updated_at | DATETIME(6) | no | |
| deleted_at | DATETIME(6) | yes | |

- Index: `(deleted_at)`.
- Check: `currency = 'INR'` (relaxed by a later migration if multi-currency is built).

### 3.5 `circle_members`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| circle_id | BIGINT UNSIGNED | no | FK circles, ON DELETE CASCADE |
| user_id | BIGINT UNSIGNED | yes | FK users, ON DELETE RESTRICT; null for a placeholder |
| display_name | VARCHAR(80) | no | name shown inside this circle |
| role | VARCHAR(10) | no | `ADMIN`, `MEMBER` |
| status | VARCHAR(10) | no | `ACTIVE`, `LEFT`, `REMOVED` |
| joined_at | DATETIME(6) | no | |
| left_at | DATETIME(6) | yes | |

- Unique: `uq_member_circle_user (circle_id, user_id)`. MySQL allows many nulls, so placeholders do not collide.
- Unique: `uq_member_id_circle (id, circle_id)`, the target of the composite foreign keys in 2.1.
- Index: `(user_id, status)` for "my circles"; `(circle_id, status)`.
- Check: `role IN ('ADMIN','MEMBER')`, `status IN ('ACTIVE','LEFT','REMOVED')`.
- Application rules: placeholders are always `MEMBER`; each live circle has at least one `ACTIVE` admin with a non-null `user_id`; at most 50 active members.
- Rows are never hard-deleted while the circle exists, with one exception: a placeholder that nothing references (section 4). A member who rejoins reactivates their old row.

### 3.6 `invitations`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| circle_id | BIGINT UNSIGNED | no | FK circles, ON DELETE CASCADE |
| member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE CASCADE; the placeholder being offered |
| token_hash | CHAR(64) | no | |
| created_by_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| expires_at | DATETIME(6) | no | 7 days after creation |
| accepted_at | DATETIME(6) | yes | |
| accepted_by_user_id | BIGINT UNSIGNED | yes | FK users, ON DELETE SET NULL |
| revoked_at | DATETIME(6) | yes | |
| created_at | DATETIME(6) | no | |

- Unique: `(token_hash)`. Index: `(member_id)`.
- Application rule: at most one usable invitation per member; creating a new one revokes the previous.

### 3.7 `expenses`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| circle_id | BIGINT UNSIGNED | no | FK circles, ON DELETE CASCADE |
| description | VARCHAR(120) | no | |
| amount_minor | BIGINT | no | |
| paid_by_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| category | VARCHAR(20) | no | `FOOD`, `TRAVEL`, `HOME`, `SHOPPING`, `ENTERTAINMENT`, `OTHER` |
| expense_date | DATE | no | |
| note | VARCHAR(500) | yes | |
| split_type | VARCHAR(10) | no | `EQUAL`, `EXACT`, `PERCENT`, `SHARES` |
| recurring_id | BIGINT UNSIGNED | yes | FK recurring_expenses, ON DELETE SET NULL |
| created_by_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| idempotency_key | CHAR(36) | yes | |
| version | INT | no | default 0 |
| created_at, updated_at | DATETIME(6) | no | |
| deleted_at | DATETIME(6) | yes | |
| deleted_by_member_id | BIGINT UNSIGNED | yes | FK circle_members, ON DELETE SET NULL |

- Check: `amount_minor BETWEEN 1 AND 10000000000`; category and split type value lists.
- Unique: `uq_expense_idem (circle_id, idempotency_key)`; `uq_expense_recurrence (recurring_id, expense_date)`; `uq_expense_id_circle (id, circle_id)` (2.1).
- `recurring_id` and `deleted_by_member_id` are single-column keys set only by the server (2.1).
- Indexes: `(circle_id, deleted_at, expense_date DESC, id DESC)` for lists; `(paid_by_member_id)`; `(circle_id, category)`.
- A FULLTEXT index is not used; search is `LIKE` on description within one user's circles, which is small.

### 3.8 `expense_splits`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| expense_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to expenses (2.1), ON DELETE CASCADE |
| circle_id | BIGINT UNSIGNED | no | Copied from the parent row; part of both composite keys |
| member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| share_minor | BIGINT | no | the computed share |
| split_value | BIGINT | yes | the raw input: null (equal), paise (exact), basis points (percent), hundredths of a share (shares) |

- Unique: `(expense_id, member_id)`. Index: `(member_id)`.
- Check: `share_minor >= 0`.
- Application invariant, asserted in the service and in tests: the shares of an expense sum to its `amount_minor`. Editing an expense replaces all its split rows in one transaction.

### 3.9 `settlements`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| circle_id | BIGINT UNSIGNED | no | FK circles, ON DELETE CASCADE |
| from_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT; the payer |
| to_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT; the receiver |
| amount_minor | BIGINT | no | |
| settled_on | DATE | no | |
| note | VARCHAR(200) | yes | |
| created_by_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| idempotency_key | CHAR(36) | yes | |
| created_at | DATETIME(6) | no | |
| deleted_at | DATETIME(6) | yes | |

- Check: `amount_minor BETWEEN 1 AND 10000000000`; `from_member_id <> to_member_id`.
- Unique: `(circle_id, idempotency_key)`. Indexes: `(circle_id, deleted_at, settled_on DESC)`, `(from_member_id)`, `(to_member_id)`.

### 3.10 `recurring_expenses`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| circle_id | BIGINT UNSIGNED | no | FK circles, ON DELETE CASCADE |
| description | VARCHAR(120) | no | |
| amount_minor | BIGINT | no | |
| paid_by_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| category | VARCHAR(20) | no | |
| note | VARCHAR(500) | yes | |
| split_type | VARCHAR(10) | no | |
| frequency | VARCHAR(10) | no | `WEEKLY`, `MONTHLY` |
| anchor_day | TINYINT | yes | 1 to 31 for monthly; null for weekly |
| start_date | DATE | no | |
| next_run_date | DATE | no | |
| end_date | DATE | yes | |
| status | VARCHAR(10) | no | `ACTIVE`, `PAUSED`, `ENDED` |
| needs_attention | BOOLEAN | no | default false; true when the system paused it because someone in it left the circle |
| created_by_member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| version | INT | no | default 0 |
| created_at, updated_at | DATETIME(6) | no | |

- Check: amount range; value lists; `end_date IS NULL OR end_date >= start_date`; `anchor_day BETWEEN 1 AND 31`.
- Unique: `uq_recurring_id_circle (id, circle_id)` (2.1).
- Index: `(status, next_run_date)` for the job; `(circle_id)`.

### 3.11 `recurring_expense_splits`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| recurring_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to recurring_expenses (2.1), ON DELETE CASCADE |
| circle_id | BIGINT UNSIGNED | no | Copied from the parent row; part of both composite keys |
| member_id | BIGINT UNSIGNED | no | Composite FK with `circle_id` to circle_members (2.1), ON DELETE RESTRICT |
| split_value | BIGINT | yes | same meaning as in `expense_splits` |

- Unique: `(recurring_id, member_id)`.

### 3.12 `activity_logs`

| Column | Type | Null | Notes |
|---|---|---|---|
| id | BIGINT UNSIGNED | no | PK |
| circle_id | BIGINT UNSIGNED | no | FK circles, ON DELETE CASCADE |
| actor_member_id | BIGINT UNSIGNED | yes | FK circle_members, ON DELETE SET NULL; null for system events |
| type | VARCHAR(40) | no | see list below |
| entity_type | VARCHAR(20) | yes | `EXPENSE`, `SETTLEMENT`, `MEMBER`, `CIRCLE`, `RECURRING` |
| entity_id | BIGINT UNSIGNED | yes | not a foreign key, so entries survive purges |
| details | JSON | no | snapshot for display, for example `{"description":"Dinner","amountMinor":480000}` |
| created_at | DATETIME(6) | no | |

- Index: `(circle_id, id DESC)`.
- Types: `CIRCLE_CREATED`, `CIRCLE_UPDATED`, `MEMBER_ADDED`, `MEMBER_JOINED`, `MEMBER_RENAMED`, `MEMBER_ROLE_CHANGED`, `MEMBER_LEFT`, `MEMBER_REMOVED`, `ACCOUNT_DELETED`, `EXPENSE_ADDED`, `EXPENSE_UPDATED`, `EXPENSE_DELETED`, `EXPENSE_RESTORED`, `SETTLEMENT_RECORDED`, `SETTLEMENT_DELETED`, `SETTLEMENT_RESTORED`, `RECURRING_CREATED`, `RECURRING_UPDATED`, `RECURRING_PAUSED`, `RECURRING_RESUMED`, `RECURRING_ENDED`, `RECURRING_NEEDS_ATTENTION`, `RECURRING_DELETED`.
- Rows are append-only. They are written in the same transaction as the change they describe.

## 4. Deletion behaviour

| What is deleted | Behaviour |
|---|---|
| Expense | Soft delete (`deleted_at`, `deleted_by_member_id`). Excluded from balances and lists. Restorable. Splits are kept. |
| Settlement | Soft delete. Excluded from balances. |
| Circle | Soft delete by an admin. Hidden everywhere immediately. A nightly job hard-deletes circles soft-deleted more than 30 days ago. Because member references are `RESTRICT`, the job deletes child rows explicitly in dependency order inside one transaction (activity, invitations, recurring splits, expense splits, expenses, recurring templates, settlements, members, then the circle) and does not rely on cascade ordering. |
| Member leaves or is removed | Row kept with status `LEFT` or `REMOVED`. Allowed only at zero net balance. Open invitations for the member are revoked. Recurring templates that include the member are paused. |
| Placeholder member that no expense, split, settlement or recurring template references (deleted rows included) | Hard delete allowed (admin). Its invitations cascade. Any other placeholder is removed like a normal member: status `REMOVED` at zero balance. |
| User account | Row anonymised (3.1), with `email_verified_at` cleared too. Refresh and auth tokens deleted. Every member row of the user, in any circle and any state, keeps its link to the anonymised user and gets `display_name = 'Deleted user'`. In live circles where the user was active: status `LEFT` where the balance is zero; where it is not, the row stays `ACTIVE` with role `MEMBER` so the others can settle with it, and an admin removes it afterwards. Recurring templates that include the member are paused and flagged in both cases. If the user was the only admin, the role passes to the longest-standing active member whose account is active (`MEMBER_ROLE_CHANGED` with no actor), or the circle is soft-deleted when there is none. An `ACCOUNT_DELETED` entry with no actor and no name is added to each circle that remains. Names copied into earlier activity entries are overwritten: `name`, `from` and `to` in entries about that member, and `from` or `to` in entries about settlements the member paid or received. |
| Recurring template | Hard delete; generated expenses remain with `recurring_id` set to null. |
| Expired tokens and invitations | Purged nightly once 30 days past expiry: refresh tokens, email-verification and password-reset tokens, and invitations (`PurgeJob`, 03:15 Indian time). The member an invitation was for is not affected. |

`ON DELETE RESTRICT` on every member reference from money tables is deliberate: the database itself refuses to remove a member who appears in the ledger.

## 5. Key queries the indexes serve

| Query | Index used |
|---|---|
| Circles for a user | `circle_members (user_id, status)` |
| Expense list for a circle, newest first, paged | `expenses (circle_id, deleted_at, expense_date DESC, id DESC)` |
| Net balances for a circle | grouped sums over `expenses (circle_id, …)`, `expense_splits (expense_id)`, `settlements (circle_id, …)` |
| A user's share by category or month | `expense_splits (member_id)` joined to `expenses` |
| Due recurring templates | `recurring_expenses (status, next_run_date)` |
| Activity feed | `activity_logs (circle_id, id DESC)` |

## 6. Migrations

| File | Contents |
|---|---|
| `V1__users_and_tokens.sql` | users, refresh_tokens, auth_tokens |
| `V2__circles_and_members.sql` | circles, circle_members, invitations, activity_logs |
| `V3__expenses.sql` | expenses (without `recurring_id`), expense_splits |
| `V4__settlements.sql` | settlements |
| `V5__recurring.sql` | recurring_expenses, recurring_expense_splits; adds `recurring_id`, its foreign key and the `uq_expense_recurrence` key to expenses |

Each migration lands in the phase that needs it. Development seed data is loaded by a `dev`-profile runner, not by a migration.
