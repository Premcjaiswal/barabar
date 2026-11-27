# UI / UX Specification

## 1. Design direction

**Idea: a well-kept paper ledger.** The app should feel like a friend's neat account book, not an analytics dashboard. That gives us a look of our own and rules out the usual grid of metric tiles.

Signature elements:
- **Statement sentences instead of KPI tiles.** The overview opens with one typeset line: "You're owed ₹16,185.00 and you owe ₹1,612.50."
- **Ledger rows.** Name on the left, amount on the right, joined by a fine dotted leader, with hairline rules between rows.
- **Seals.** Each circle has a round monogram stamp in a muted colour with a small line icon, instead of illustration banners.
- **Tabular numerals** everywhere amounts appear, so columns align.
- **Restraint.** One accent colour, used for the primary action and the active state only. No gradients, no glass effects, no decorative charts.

## 2. Design tokens

### 2.1 Colour

| Token | Value | Use |
|---|---|---|
| `paper` | `#F6F1E7` | Page background |
| `surface` | `#FFFDF8` | Cards, dialogs, inputs |
| `sunken` | `#EFE8DA` | Hover rows, chips, skeletons |
| `line` | `#E3DACA` | Hairlines and borders |
| `ink` | `#1F1D1A` | Headings and body text |
| `ink-soft` | `#6B655C` | Secondary text |
| `accent` | `#C2541D` | Primary buttons, active tab, focus ring |
| `accent-ink` | `#A8440F` | Accent-coloured text and links on paper |
| `accent-wash` | `#F6E3D3` | Selected chips, highlights |
| `owed` | `#2F6B4F` | Amounts owed to you |
| `owed-wash` | `#DFEAE1` | Green seals and highlights |
| `owe` | `#A3382A` | Amounts you owe, destructive actions |
| `owe-wash` | `#F7E1DC` | Destructive button background, error banners |
| `charcoal` | `#26231F` | The one dark surface (statement card on mobile, toasts) |

Rules: colour never carries meaning alone; every balance also has a sign or the words "you get" / "you owe". All text pairs must meet WCAG AA (4.5:1); this is verified with a contrast checker when the tokens are implemented in Phase 1, and values are adjusted if any pair falls short.

### 2.2 Typography

| Role | Font | Size / line height |
|---|---|---|
| Display (landing headline) | Instrument Serif 400 | 56 / 60 desktop, 38 / 42 mobile |
| Page title | Instrument Serif 400 | 36 / 42 desktop, 28 / 34 mobile |
| Section heading | Instrument Serif 400 | 24 / 30 |
| Statement amount | Instrument Serif 400, tabular | 40 / 44 |
| Body | Hanken Grotesk 400 | 16 / 24 |
| Label, button | Hanken Grotesk 600 | 14 / 20 |
| Caption, overline | Hanken Grotesk 600, +6% tracking, uppercase for overlines | 12 / 16 |

Fonts are self-hosted (`@fontsource`), with `font-display: swap` and Georgia / system-ui fallbacks. Amounts use `font-variant-numeric: tabular-nums`.

### 2.3 Shape, space, motion

- Spacing scale: 4, 8, 12, 16, 24, 32, 48, 64.
- Radius: 10 inputs and buttons, 16 cards, 20 dialogs, full for seals and chips.
- Shadow: cards have a 1px `line` border and no shadow; dialogs and popovers use `0 12px 32px rgba(31,29,26,0.12)`.
- Motion: 150 ms ease-out for hover and press, 220 ms for dialogs (fade and 8px rise). Amounts that change count briefly to their new value. All motion is removed under `prefers-reduced-motion`.
- Icons: Lucide, 1.5px stroke, 20px.

## 3. Layout and navigation

| Breakpoint | Layout |
|---|---|
| Mobile, under 640px | Single column, 16px gutters. Bottom navigation with four items and a raised centre "Add" button. Dialogs become full-height bottom sheets. |
| Tablet, 640 to 1023px | Single column up to 720px wide, 24px gutters. Bottom navigation remains. Dialogs are centred, 560px. |
| Desktop, 1024px and up | Left rail 232px (wordmark, navigation, "Add expense" button, user menu at the bottom). Content column up to 880px. From 1280px, circle pages add a 300px right column for balances; below that the balances sit above the expenses in the single column. |

Navigation items: Overview, Circles, Activity, Insights. Account lives in the user menu on desktop and behind the avatar in the top bar on mobile.

A navigation item, menu entry or control is added in the roadmap phase that delivers the page or behaviour behind it, never earlier. For example, the Insights item and the "Repeat" control in the expense dialog appeared in Phase 7. Since Phase 8 the foot of the rail holds a link to the Account page (the user's name) and "Log out"; on smaller screens the avatar in the top bar links to the Account page, which has "Log out" on it. The rail's "Add expense" button and the raised "Add" in the middle of the bottom navigation also arrived in Phase 8: they work on every page, ask which circle the expense is for when there is more than one, and say that a circle is needed first when there is none.

Routes:

| Path | Page | Access |
|---|---|---|
| `/` | Landing (redirects to `/overview` when signed in) | public |
| `/goodbye` | Shown once, straight after deleting an account; anyone else is sent to `/` | public |
| `/login`, `/register` | Auth | public |
| `/forgot-password`, `/reset-password` | Password reset | public |
| `/verify-email` | Email verification result | public |
| `/join` | Invitation (token in the fragment) | public preview, sign-in to accept |
| `/privacy`, `/terms` | Legal | public |
| `/overview` | Overview | signed in |
| `/circles`, `/circles/:id` | Circle list, circle detail | signed in |
| `/circles/:id/expenses`, `/circles/:id/settings`, `/circles/:id/recurring` | Full expense list, circle settings, recurring expenses | signed in |
| `/expenses` | All expenses across circles | signed in |
| `/activity`, `/insights`, `/account` | | signed in |
| `*` | Not found | |

## 4. Pages

Every page lists its content and its loading, empty and error states.

### 4.1 Overview
- **Content:** greeting with the date. Statement block: "You're owed ₹X" and "You owe ₹Y" as two typeset lines with a hairline between, then "Your share this month: ₹Z". Circle list as ledger rows (seal, name, member count, your balance). Recent expenses (5) with a "See all" link.
- **Loading:** skeleton lines matching the statement and three row skeletons.
- **Empty (no circles):** a short welcome, "Start your first circle" primary button and "Have an invite link?" secondary link.
- **Empty (circles but no expenses):** the statement reads "All square. Nothing owed either way." and the recent list shows "No expenses yet" with an "Add expense" button.
- **Error:** inline panel "We couldn't load your overview" with Retry.

### 4.2 Circles list
- **Content:** page title, "New circle" button, ledger rows for each circle, "Have an invite link?" at the bottom.
- **Empty:** illustration-free message "No circles yet" with the create button.
- **Loading / error:** row skeletons; retry panel.

### 4.3 Circle detail
- **Header:** seal, name, description, member count; "Add expense" primary; overflow menu (Settings, Recurring expenses, Leave circle).
- **Your position:** one sentence, for example "In this circle you're owed ₹14,085.00."
- **Balances panel** (right column on desktop, below the header otherwise): "Who pays whom" list of debts, rows involving you first; "Simplify debts" switch (admin only, read-only label for others) with a one-line explanation; "Settle up" button.
- **Members strip:** avatars with names; placeholders show a dashed outline and "Not joined yet"; "Add a person" button.
- **Expenses:** grouped by date with search, category filter and "See all".
- **Empty (only you):** "It's just you so far" with "Add a person".
- **Empty (no expenses):** "Nothing to split yet" with "Add expense".
- **All settled:** balances panel shows "Everyone is square."
- **Not found / no access:** the shared Not Found page; it does not reveal whether the circle exists.

### 4.4 Expense list (circle and all-circles)
- **Content:** search field, category chips, date range, "Show deleted" toggle (circle view). Rows: date, description, category icon, "Asha paid ₹4,800.00", and your effect ("you lent ₹3,600.00" in `owed`, "you borrowed ₹1,200.00" in `owe`, or "not involved" in `ink-soft`). Paged with "Load more".
- **Empty with filters:** "No expenses match" with "Clear filters".
- **Deleted rows:** struck through, with "Restore" when permitted.

### 4.5 Activity
- **Content:** timeline grouped by day. Each entry is a sentence built from the event type ("Asha added Dinner, ₹4,800.00, in Goa 2026") with a relative time. Deleted-expense entries carry a "Restore" action when allowed. Deleted-payment entries carry it too. Filter by circle (the choice is kept in the address as `?circle=`). Earlier entries load with a "Load earlier activity" button.
- **Empty:** "Nothing has happened yet."

### 4.6 Insights
- **Content:** range picker (This month, Last 3 months, Last 6 months as the default, This year, Custom up to 24 months) and circle filter. Total share as a statement line. "By category": six ledger rows with thin horizontal bars, amount and percentage. "By month": a simple bar chart with value labels and an accessible data table alternative. "By circle": ledger rows.
- **Empty:** "No spending in this period."
- Charts are plain SVG, drawn at the width of their container so text keeps its size on a phone. Every bar can be focused and names its month and amount; hover shows the same. Amount labels are drawn only when there is room, and the figures are always available as a table under the chart.
- A line at the foot links to the Account page, where the CSV download lives.

### 4.7 Recurring expenses (per circle)
- **Content:** list with description, amount, frequency, next date, status chip (Active, Paused, Ended, Needs attention). Row actions, for the person who created it or an admin: Edit, Pause or Resume, Delete. Reached from a link on the circle page, which also shows a notice when a repeating expense has stopped and needs attention.
- **Empty:** "No repeating expenses. Add rent, subscriptions or anything regular." with a create button.

### 4.8 Account
- **Sections:** Profile (name, email with verified badge or "Resend verification", phone); Security (change or set password, Google link status when Google sign-in is enabled, "Log out"); Your data ("Export expenses as CSV"); Legal (Privacy, Terms); Danger zone ("Delete account").
- **States:** each section saves independently with inline success ("Saved") and field errors.
- **Name:** changing it does not rename the person inside circles they are already in; the field says so and points to the circle's page.
- **Google link status** is shown only when the server offers Google sign-in.
- **Delete account** opens a dialog that first loads and shows what will be affected (balances not settled, circles that will be deleted, circles that get a new admin), then asks for the word DELETE and, for accounts that have one, the password. If that information cannot be loaded, deletion is not offered. Afterwards the person lands on a "Your account is deleted" page.

### 4.9 Landing
- **Hero:** wordmark, headline, one-line description, "Create an account" and "Log in".
- **Interactive demo:** a sample trip with four people and three preset expenses the visitor can add or remove with one tap; a toggle between "equal" and "by shares" for one expense; the "who pays whom" list and each person's balance update live using the same split engine as the app. It is clearly labelled as an example, stores nothing and sends nothing. Its result panel is the page's one dark surface and is announced to screen readers when it changes.
- **Three short explanations** in ledger style (add, split, settle), then a closing call to action and the footer (Privacy, Terms).
- No fake testimonials, statistics or logos.

### 4.10 Auth pages
- **Register:** name, email, password with strength hint and show/hide, "Continue with Google", link to log in, and a sentence saying that creating an account accepts the Terms, with links to Terms and Privacy. Every signed-out page has Privacy and Terms links at its foot.
- **Login:** email, password, "Forgot password?", "Continue with Google".
- **Google button:** "Continue with Google" and its "or" divider are rendered only when `/config` returns a client ID. Without one, both pages show the email form alone, with no disabled or placeholder button.
- **Forgot / reset password, verify email:** single-purpose cards with clear success and expired-link states.
- **Errors:** field messages under inputs; a banner for wrong credentials and for rate limiting ("Too many attempts. Try again in a minute.").
- After signing in, the user returns to the page they were trying to reach (including an invitation).

### 4.11 Join (invitation)
- **Valid link:** "Asha invited you to Goa 2026 as Rohit", member count, and "Join circle". Signed-out visitors see "Log in to join" and "Create an account"; the invitation survives the sign-in round trip.
- **Expired, revoked or used:** explanation and "Ask for a new link".
- **Already a member:** "You're already in this circle" with a link to it.

### 4.12 Legal and system pages
- Privacy and Terms: readable text pages with a numbered table of contents (beside the text on desktop, above it otherwise) and a "last updated" date. They state what the application actually does; when behaviour changes, the text changes in the same piece of work. The contact address comes from `VITE_CONTACT_EMAIL` at build time (set in `frontend/.env.production`); without it the pages say that this copy has no contact address.
- A member whose account was deleted is shown as "Deleted user" with "Account deleted" beneath, and is offered neither an invite link nor the admin role.
- Not found (404), generic error boundary ("Something went wrong" with Reload), and an offline banner when requests fail for network reasons.

## 5. Dialogs

All dialogs trap focus, close on Escape and on the close button, return focus to the trigger, and warn before discarding unsaved input.

| Dialog | Contents and behaviour |
|---|---|
| **Add / edit expense** | Circle picker (when opened outside a circle), description, amount with ₹ prefix, paid by (member chips), date. "More options" reveals split type tabs (Equal, Exact, Percent, Shares), participant checklist with per-person inputs, category, note, and "Repeat" (None, Weekly, Monthly, with optional end date). A live footer shows each person's computed share and, for Exact and Percent, "₹120.00 left to assign" or "Over by 5%". Submit is disabled until valid. |
| **Expense detail** | Full breakdown of shares, who added it and when, note, Edit and Delete where permitted. |
| **Settle up** | Suggested payments involving you as selectable rows; or choose payer and receiver manually (admins: any pair). Amount prefilled, date, note. Plain statement: "This records a payment. It does not move money." Warns if the amount exceeds what is owed. |
| **New circle / edit circle** | Name, description, seal icon picker. |
| **Add a person** | Name; on success shows the invite link with Copy and native Share, plus its expiry. |
| **Member actions** | Rename, make admin or member, copy new invite link, revoke link, remove. |
| **Confirmations** | Delete expense ("You can restore it from Activity"), delete settlement, remove member, leave circle, delete circle (type the circle name), delete account (shows outstanding balances and affected circles, type DELETE and enter password), log out everywhere after a password change. Destructive buttons use `owe` colouring and are never the default-focused control. |
| **Stale edit** | "This expense was changed by someone else." Options: Reload the latest version, or Cancel. |

## 6. Shared components

Button (primary, secondary, quiet, destructive; with loading state), IconButton, TextField, MoneyField, DateField, Select, Chip and ChipGroup, Switch, Checkbox, Tabs, Dialog / Sheet, ConfirmDialog, Popover menu, Toast, Banner, Seal, Avatar and AvatarStack, LedgerRow, Amount (handles sign, colour and wording), StatementBlock, EmptyState, ErrorState, Skeleton, Pagination ("Load more"), BarRow, MonthBars, AppShell (rail, top bar, bottom navigation).

## 7. Interaction rules

- **Feedback:** every mutation shows a pending state on its button, then a toast ("Expense added"). Deleting an expense shows a toast with "Undo".
- **Validation:** on blur and on submit; messages say what to do ("Enter an amount above ₹0"). Server field errors map onto the same fields.
- **Money input:** accepts digits, commas and up to two decimals; formats on blur; rejects anything else as it is typed.
- **Session expiry:** the app refreshes silently; if that fails the user is sent to log in and returned afterwards, with form input preserved where possible.
- **Unverified email:** a dismissible banner with "Resend email". It does not block use of the app.
- **Dates:** shown as "25 Nov 2026"; "Today" and "Yesterday" in lists.
- **Numbers:** Indian digit grouping (₹1,00,000.00).

## 8. Accessibility

- Semantic landmarks and one `h1` per page; logical heading order.
- All controls reachable and operable by keyboard; visible 2px `accent` focus ring with offset.
- Form fields have visible labels; errors are linked with `aria-describedby`.
- Balance changes are announced through an `aria-live="polite"` region.
- Touch targets at least 44 by 44px.
- Charts have a text or table equivalent.
- Automated axe checks run in the end-to-end suite.

## 9. Writing style

Plain, warm and brief. Sentence case. Use "you". Say what happened and what to do next. Avoid jargon ("Couldn't save. Check your connection and try again."). Amounts always include the currency symbol and two decimals.
