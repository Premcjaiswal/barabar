# Project Plan

Status: Phase 0 (planning) complete and revised after review; awaiting approval to start Phase 1. No application code exists yet.
Last updated: 2026-11-25

## 1. What we are building

A web application for groups of friends, flatmates and travellers to record shared expenses and see who owes whom. It is inspired by the feature set of HoodTally, but the name, wording, visual design, data model and code are our own.

**Name: Barabar** (Hindi for "equal / even"). Groups are called **circles**, not "hoods", because "hood" is the reference product's own brand word. Both names are final and are used consistently in every document.

| Reference term | Our term |
|---|---|
| HoodTally | Barabar |
| Hood | Circle |
| Hood creator / admin | Circle admin |

## 2. Reference feature analysis

What the reference does, and what we take from it.

| Area | Reference behaviour | Our plan |
|---|---|---|
| Landing page | Headline, small interactive split demo, sign-up panel | Same idea, different layout and a richer demo (section 4.9 of UI spec) |
| Authentication | Google and email | Email + password with verification and reset, plus Google sign-in |
| Dashboard | Owed / owe / share-this-month, group cards, recent expenses | Same data, presented as a statement rather than three KPI tiles |
| Groups | Name, description, icon, members, admin role | Same, plus member roles that can be changed and a leave flow |
| Invitations | Name + email/phone creates a link | Add a person by name immediately, then share a claim link (see 3.1) |
| Expenses | Equal, exact, percent, shares; category; date; note; repeat | Same, plus edit, soft delete with restore, and idempotent submit |
| Balances | Pairwise list, "simplify debts" toggle | Same, with both modes documented and tested |
| Settle up | Records a payment, moves no money | Same. A UPI pay link is in the backlog (3.9) |
| Activity | Per-group event list | Per-circle and combined timeline with structured events |
| Insights | Share by category, last six months | Same, plus by circle and a date range |
| Account | Profile, CSV export, legal pages, deletion | Same, with a defined deletion policy (see 3.6) |
| Demo workspace | Full in-browser sample workspace | Backlog (3.9); the interactive landing demo is in scope |

## 3. Gaps, edge cases and improvements

These are things the reference either does not show or leaves ambiguous. Each one has a decision.

### 3.1 Members who have not signed up yet
Problem: on a trip you want to add an expense now, not after everyone registers.
Decision: a circle member is its own record that may or may not be linked to a user account. An admin or member adds "Rohit" by name; Rohit can immediately be included in expenses. An invite link lets the real Rohit claim that member record, and all past expenses follow him. All money references point at the member record, never directly at a user.

### 3.2 Editing and deleting
- Expenses can be edited by their creator or a circle admin. Edits use optimistic locking so two people editing the same expense cannot silently overwrite each other.
- Deleting an expense or settlement is a soft delete. It can be restored from the activity timeline by the creator or an admin.
- Deleting a circle is admin-only, needs the circle name typed to confirm, and is a soft delete purged after 30 days.

### 3.3 Leaving and removing members
- A member can leave, or be removed by an admin, only when their net balance in the circle is exactly zero.
- A departed member's record stays (status `LEFT` or `REMOVED`) so history remains correct.
- A circle must always have at least one admin who has an account. The last admin cannot leave without promoting someone or deleting the circle.

### 3.4 Money and rounding
- Every amount is an integer number of paise in the database, the API and the frontend state.
- Splits that do not divide evenly use the largest-remainder method so shares always sum exactly to the total.
- The frontend parses typed amounts as strings into paise. No floating-point arithmetic touches money anywhere.

### 3.5 Double submits and concurrency
- Creating an expense or settlement carries a client-generated idempotency key, so a double tap or a retried request cannot create duplicates.
- All ledger-changing operations in one circle are serialised by a row lock on the circle.

### 3.6 Account deletion
- The user's personal data is erased and the account is anonymised. Their member records remain as "Deleted user" so other people's balances do not change.
- If they are the only admin, admin rights pass to the longest-standing member with an account. If no such member exists, the circle is deleted.
- The user is warned about outstanding balances before confirming.

### 3.7 Scope decisions that keep this a realistic college project

| Decision | Reason |
|---|---|
| INR only in version 1; `currency` column exists for later | Multi-currency affects every total, chart and export. Not worth the risk. |
| One payer per expense | Multi-payer expenses are rare and complicate every formula. |
| Fixed category list | Custom categories add CRUD screens with little value. |
| Balances computed on read, not stored | Removes a whole class of consistency bugs. Fast enough at this scale. |
| No real payments | We record settlements only, like the reference. |
| No push or email reminders in version 1 | Needs a notification system. Listed in the backlog. |

### 3.8 Improvements over the reference that are in scope
1. Placeholder members (3.1).
2. Edit and restore, not only delete (3.2).
3. Password reset and email verification.
4. Insights by circle and date range.
5. Combined activity timeline across circles.
6. Recurring expenses with pause, resume and a visible schedule.
7. Keyboard-accessible dialogs, visible focus, reduced-motion support.

### 3.9 Backlog (explicitly out of version 1)
Multi-currency, multi-payer expenses, receipt photos, reminders, dark theme, installable PWA, full in-browser demo workspace, UPI pay link and QR, comments on expenses.

## 4. Roles and permissions

| Action | Member | Admin |
|---|---|---|
| View circle, expenses, balances, activity | Yes | Yes |
| Add an expense | Yes | Yes |
| Edit / delete / restore an expense | Own only | Any |
| Record a settlement | Only if they are payer or receiver | Any pair |
| Delete a settlement | Own only | Any |
| Create a recurring expense | Yes | Yes |
| Edit / pause / resume / delete a recurring expense | Own only | Any |
| Add a person, create or revoke their invite link | Yes | Yes |
| Rename a member | Own name only | Any |
| Change a role, remove a member | No | Yes |
| Edit circle details, toggle simplify debts | No | Yes |
| Delete the circle | No | Yes |
| Leave the circle | Yes (zero balance) | Yes (zero balance, not the last admin) |

Non-members get `404 Not Found` for any circle resource, so the API never confirms that a circle exists.

## 5. Technology summary

Your preferred stack is kept as-is. Additions are listed with reasons in ARCHITECTURE.md section 2.

- Frontend: React + Vite + TypeScript
- Backend: Java 21, Spring Boot, Spring Security, Spring Data JPA, Maven
- Database: MySQL 8 with Flyway migrations
- Auth: short-lived JWT access token plus rotating refresh token
- API: REST, JSON, versioned under `/api/v1`

## 6. Document map

| Document | Contents |
|---|---|
| PROJECT_PLAN.md | This file: scope, decisions, permissions, risks |
| ARCHITECTURE.md | Stack evaluation, structure, business logic and algorithms, security, testing, deployment |
| DATABASE_SCHEMA.md | Tables, keys, indexes, constraints, deletion behaviour |
| API_SPECIFICATION.md | Every endpoint, payloads, validation and errors |
| UI_UX_SPECIFICATION.md | Design system, pages, components, states, responsive rules |
| DEVELOPMENT_ROADMAP.md | Phases with tasks, acceptance criteria, tests, and the progress record |

## 7. Finalized decisions

Confirmed on 2026-11-25. These are no longer open.

| Decision | Outcome |
|---|---|
| Product name | Barabar |
| Group terminology | Circles |
| Placeholder members (3.1) | Enabled |
| Currency | INR only for version 1 |
| Deployment target | Public deployment, delivered in Phase 9. Development and demos before then run locally with Docker Compose. |
| Google sign-in | Optional. Email and password authentication works on its own; Google sign-in switches on only when a client ID is configured. |

Items to obtain later, none of which block Phases 1 to 8:

- A Google Cloud OAuth client ID, whenever the team wants to enable Google sign-in.
- For Phase 9: a server, a domain name and an SMTP account for verification and reset emails. Development uses a local mail catcher.

## 8. Risks

| Risk | Mitigation |
|---|---|
| Rounding or balance bugs | Pure, heavily tested split and balance module; shared test vectors for Java and TypeScript; invariant "all net balances sum to zero" asserted in tests |
| Authorisation holes | One membership check used by every circle endpoint; a test matrix that calls each endpoint as outsider, member and admin |
| Scope creep | Backlog in 3.9; each phase has fixed acceptance criteria |
| Team members blocked on each other | API specification is fixed first, so frontend and backend can work in parallel against it |
| Deadline pressure | Phases 1 to 6 alone form a complete, demonstrable product; 7 to 9 add depth |

## 9. Definition of done (every phase)

- All acceptance criteria in the roadmap are met.
- Unit and integration tests for the phase pass in CI.
- No button, link or menu item exists without working behaviour behind it.
- Loading, empty and error states exist for every new screen.
- The progress record in DEVELOPMENT_ROADMAP.md is updated.
