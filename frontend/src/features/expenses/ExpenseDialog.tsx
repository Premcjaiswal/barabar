import { useState } from 'react'
import { Button } from '../../components/Button'
import { ChoiceChips } from '../../components/ChoiceChips'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { MoneyField } from '../../components/MoneyField'
import { useToast } from '../../components/Toast'
import { ApiError } from '../../lib/api'
import { cn } from '../../lib/cn'
import { formatDate, todayIso } from '../../lib/dates'
import { formatAmount, formatMoney, isPartialMoney } from '../../lib/money'
import type { SplitType } from '../../lib/split'
import type { CircleDetail, Member } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { recurringApi } from '../recurring/api'
import type { Frequency, Recurring, RecurringInput } from '../recurring/api'
import { CATEGORIES, CATEGORY_LABELS, expensesApi, useRefreshLedger } from './api'
import type { Category, Expense, ExpenseInput } from './api'
import { formatHundredths, previewSplit } from './splitForm'
import type { SplitDraft } from './splitForm'

const SPLIT_OPTIONS: Array<{ value: SplitType; label: string }> = [
  { value: 'EQUAL', label: 'Equally' },
  { value: 'EXACT', label: 'Exact amounts' },
  { value: 'PERCENT', label: 'Percentages' },
  { value: 'SHARES', label: 'Shares' },
]

const ENTRY_HELP: Record<Exclude<SplitType, 'EQUAL'>, { suffix: string; prefix: string; label: string }> = {
  EXACT: { prefix: '₹', suffix: '', label: 'amount' },
  PERCENT: { prefix: '', suffix: '%', label: 'percentage' },
  SHARES: { prefix: '', suffix: 'shares', label: 'shares' },
}

function nextDay(iso: string): string {
  const date = new Date(`${iso}T00:00:00Z`)
  date.setUTCDate(date.getUTCDate() + 1)
  return date.toISOString().slice(0, 10)
}

/** The text to show in a person's box when editing an existing expense. */
function entryText(type: SplitType, splitValue: number | null): string {
  if (type === 'EQUAL' || splitValue === null) return ''
  return type === 'EXACT' ? formatAmount(splitValue) : formatHundredths(splitValue)
}

type Repeat = 'NONE' | Frequency

const REPEAT_OPTIONS: Array<{ value: Repeat; label: string }> = [
  { value: 'NONE', label: "Doesn't repeat" },
  { value: 'WEEKLY', label: 'Every week' },
  { value: 'MONTHLY', label: 'Every month' },
]

interface ExpenseDialogProps {
  circle: CircleDetail
  /** Present when editing an expense. */
  expense?: Expense
  /** Present when editing a repeating expense. */
  template?: Recurring
  /** Opens a new form already set to repeat, for the repeating expenses page. */
  startRepeating?: boolean
  onClose: () => void
}

/**
 * Add or edit an expense. The quick path is four fields; "More options" opens the split,
 * category and note. Shares are previewed live with the same engine the server uses, and
 * the server's answer is what is saved.
 *
 * Render it only while open, with a key, so each opening starts fresh.
 */
export function ExpenseDialog({ circle, expense, template, startRepeating = false, onClose }: ExpenseDialogProps) {
  // What the form starts from: an expense or a repeating expense being edited, or nothing.
  const source = expense ?? template
  const sourceSplits = expense
    ? expense.splits.map((s) => ({ memberId: s.memberId, displayName: s.displayName, value: s.splitValue }))
    : (template?.participants ?? [])
  const alwaysRepeats = template !== undefined || startRepeating
  const refresh = useRefreshLedger(circle.id)
  const toast = useToast()
  const people = circle.members.filter((m) => m.status === 'ACTIVE')
  const activeIds = new Set(people.map((m) => m.id))
  const you = people.find((m) => m.isYou)
  const today = todayIso()

  // One key for the life of this form: however many times Save is pressed, at most one expense is created.
  const [idempotencyKey] = useState(() => crypto.randomUUID())
  const [description, setDescription] = useState(source?.description ?? '')
  const [amountMinor, setAmountMinor] = useState<number | null>(source?.amountMinor ?? null)
  const [paidBy, setPaidBy] = useState<number>(
    source && activeIds.has(source.paidBy.id) ? source.paidBy.id : (you?.id ?? people[0].id),
  )
  const [date, setDate] = useState(expense?.expenseDate ?? today)
  const [category, setCategory] = useState<Category>(source?.category ?? (startRepeating ? 'HOME' : 'FOOD'))
  const [note, setNote] = useState(source?.note ?? '')
  const [repeat, setRepeat] = useState<Repeat>(template?.frequency ?? (startRepeating ? 'MONTHLY' : 'NONE'))
  const [endDate, setEndDate] = useState(template?.endDate ?? '')
  const [draft, setDraft] = useState<SplitDraft>(() =>
    source
      ? {
          type: source.splitType,
          included: sourceSplits.map((s) => s.memberId).filter((id) => activeIds.has(id)),
          entries: Object.fromEntries(sourceSplits.map((s) => [s.memberId, entryText(source.splitType, s.value)])),
        }
      : { type: 'EQUAL', included: people.map((m) => m.id), entries: {} },
  )
  // Anything beyond a plain equal split among everyone means the options were used, so show them.
  // A repeating expense always shows them: its schedule lives there.
  const [moreOpen, setMoreOpen] = useState(
    alwaysRepeats ||
      (source !== undefined && (source.splitType !== 'EQUAL' || sourceSplits.length !== people.length || !!source.note)),
  )
  const [touched, setTouched] = useState(false)
  const [busy, setBusy] = useState(false)
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [stale, setStale] = useState(false)

  const departed = sourceSplits.filter((s) => !activeIds.has(s.memberId)).map((s) => s.displayName)
  const repeating = repeat !== 'NONE'
  // A new repeating expense starts today or later; one being edited keeps the dates it has.
  const startError = repeating && !template && date < today ? 'A repeating expense starts today or later.' : null
  const endError =
    repeating && endDate !== '' && endDate < (template?.startDate ?? date) ? "The end date can't be before the start date." : null
  const preview = previewSplit(amountMinor, draft)
  const descriptionError = description.trim() === '' ? 'Say what it was for.' : null
  const amountError = amountMinor === null || amountMinor <= 0 ? 'Enter an amount above ₹0.' : null
  const canSubmit =
    descriptionError === null &&
    amountError === null &&
    startError === null &&
    endError === null &&
    preview.valid &&
    preview.participants !== null

  function changeType(type: SplitType) {
    setDraft((current) => ({
      type,
      included: current.included,
      // Shares start at one each, which is an equal split until someone changes a number.
      entries: type === 'SHARES' ? Object.fromEntries(current.included.map((id) => [id, '1'])) : {},
    }))
  }

  function toggle(member: Member) {
    setDraft((current) => {
      const included = current.included.includes(member.id)
        ? current.included.filter((id) => id !== member.id)
        : people.map((m) => m.id).filter((id) => id === member.id || current.included.includes(id))
      const entries = { ...current.entries }
      if (current.type === 'SHARES' && !(member.id in entries)) entries[member.id] = '1'
      return { ...current, included, entries }
    })
  }

  function setEntry(memberId: number, text: string) {
    if (!isPartialMoney(text)) return
    setDraft((current) => ({ ...current, entries: { ...current.entries, [memberId]: text } }))
  }

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setTouched(true)
    setFormError(null)
    setErrors({})
    if (!canSubmit) {
      if (preview.problem) setMoreOpen(true)
      return
    }
    const input: ExpenseInput = {
      description: description.trim(),
      amountMinor: amountMinor!,
      paidByMemberId: paidBy,
      category,
      expenseDate: date,
      note: note.trim() === '' ? null : note.trim(),
      splitType: draft.type,
      participants: preview.participants!,
    }
    setBusy(true)
    try {
      if (repeating) {
        const { expenseDate, ...rest } = input
        const schedule: RecurringInput = { ...rest, frequency: repeat, endDate: endDate === '' ? null : endDate }
        if (template) await recurringApi.update(circle.id, template.id, schedule, template.version)
        else await recurringApi.create(circle.id, { ...schedule, startDate: expenseDate })
        await refresh()
        toast.show(template ? 'Repeating expense saved' : 'Repeating expense added')
      } else {
        if (expense) await expensesApi.update(circle.id, expense.id, input, expense.version)
        else await expensesApi.create(circle.id, input, idempotencyKey)
        await refresh()
        toast.show(expense ? 'Expense saved' : 'Expense added')
      }
      onClose()
    } catch (error) {
      if (error instanceof ApiError && error.code === 'CONFLICT_STALE_VERSION') {
        setStale(true)
      } else if (error instanceof ApiError && error.fieldErrors.length > 0) {
        // A repeating expense calls its date "startDate"; it is shown under the same date field.
        setErrors(Object.fromEntries(error.fieldErrors.map((e) => [e.field === 'startDate' ? 'expenseDate' : e.field, e.message])))
        if (error.fieldErrors.some((e) => e.field === 'participants')) setMoreOpen(true)
      } else {
        setFormError(messageOf(error))
      }
      setBusy(false)
    }
  }

  if (stale) {
    return (
      <Dialog
        open
        onOpenChange={(open) => !open && onClose()}
        title="This expense was changed by someone else"
        footer={
          <>
            <Button variant="secondary" onClick={onClose}>
              Cancel
            </Button>
            <Button
              onClick={async () => {
                await refresh()
                onClose()
              }}
            >
              Load the latest version
            </Button>
          </>
        }
      >
        <p className="text-ink">
          Your changes weren't saved, so nothing of theirs was overwritten. Load the latest version, then make your
          change again.
        </p>
      </Dialog>
    )
  }

  const entry = draft.type === 'EQUAL' ? null : ENTRY_HELP[draft.type]

  return (
    <Dialog
      open
      onOpenChange={(open) => !open && onClose()}
      title={template ? 'Edit repeating expense' : startRepeating ? 'Add repeating expense' : expense ? 'Edit expense' : 'Add expense'}
      description={`In ${circle.name}`}
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-5">
        {formError && (
          <p role="alert" className="rounded-control border border-owe/30 bg-owe-wash px-3.5 py-3 text-sm">
            {formError}
          </p>
        )}
        {departed.length > 0 && (
          <p className="rounded-control border border-line bg-accent-wash px-3.5 py-3 text-sm text-ink">
            {departed.join(', ')} {departed.length === 1 ? 'has' : 'have'} left the circle and can't be in an edited
            split. Saving will divide this expense among the people below.
          </p>
        )}

        <TextField
          label="What was it for?"
          placeholder="Dinner, a weekend stay, the usual coffee"
          maxLength={120}
          value={description}
          onChange={(e) => setDescription(e.target.value)}
          error={errors.description ?? (touched ? (descriptionError ?? undefined) : undefined)}
        />
        <MoneyField
          label="Amount"
          valueMinor={amountMinor}
          onChange={setAmountMinor}
          error={errors.amountMinor ?? (touched ? (amountError ?? undefined) : undefined)}
        />
        <div>
          <ChoiceChips
            label="Paid by"
            value={paidBy}
            onChange={setPaidBy}
            options={people.map((m) => ({ value: m.id, label: m.isYou ? 'You' : m.displayName }))}
          />
          {errors.paidByMemberId && <p className="mt-1.5 text-sm text-owe">{errors.paidByMemberId}</p>}
        </div>
        {template ? (
          <p className="text-sm text-ink-soft">
            {template.status === 'ACTIVE'
              ? `The next one is on ${formatDate(template.nextRunDate)}. Changes apply from then on; expenses already created stay as they are.`
              : 'Changes apply to expenses created from now on; those already created stay as they are.'}
          </p>
        ) : (
          <TextField
            label={repeating ? 'Starts on' : 'Date'}
            type="date"
            value={date}
            max={repeating ? undefined : nextDay(today)}
            min={repeating ? today : '2000-01-01'}
            onChange={(e) => setDate(e.target.value)}
            hint={repeating && date === today ? "Today's expense is added straight away." : undefined}
            error={errors.expenseDate ?? (touched ? (startError ?? undefined) : undefined)}
          />
        )}

        {!moreOpen ? (
          <div className="flex flex-wrap items-center justify-between gap-2">
            <p className="text-sm text-ink-soft">
              Split equally among {draft.included.length === people.length ? 'everyone' : `${draft.included.length} people`}
              {preview.valid && draft.included.length > 0 && amountMinor
                ? `, about ${formatMoney(Math.floor(amountMinor / draft.included.length))} each`
                : ''}
              .
            </p>
            <button
              type="button"
              onClick={() => setMoreOpen(true)}
              className="rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4"
            >
              More options
            </button>
          </div>
        ) : (
          <>
            <ChoiceChips label="How should it be split?" value={draft.type} onChange={changeType} options={SPLIT_OPTIONS} />

            <fieldset className="flex flex-col">
              <legend className="mb-1.5 text-sm font-semibold text-ink">Between</legend>
              <ul className="divide-y divide-line rounded-control border border-line bg-surface">
                {people.map((member) => {
                  const included = draft.included.includes(member.id)
                  const share = preview.shares[member.id]
                  return (
                    <li key={member.id} className="flex min-h-12 items-center gap-3 px-3 py-1.5">
                      <label className="flex min-w-0 flex-1 cursor-pointer items-center gap-3 py-1.5">
                        <input
                          type="checkbox"
                          checked={included}
                          onChange={() => toggle(member)}
                          className="size-5 shrink-0 accent-accent"
                        />
                        <span className={cn('truncate', !included && 'text-ink-soft')}>
                          {member.isYou ? 'You' : member.displayName}
                        </span>
                      </label>
                      {included && entry && (
                        <span className="flex h-10 w-32 shrink-0 items-center gap-1 rounded-control border border-line bg-surface px-2.5 focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-accent">
                          {entry.prefix && (
                            <span aria-hidden="true" className="text-ink-soft">
                              {entry.prefix}
                            </span>
                          )}
                          <input
                            inputMode="decimal"
                            autoComplete="off"
                            aria-label={`${member.isYou ? 'Your' : `${member.displayName}'s`} ${entry.label}`}
                            value={draft.entries[member.id] ?? ''}
                            onChange={(e) => setEntry(member.id, e.target.value)}
                            placeholder="0"
                            className="tabular min-w-0 flex-1 bg-transparent text-right outline-none placeholder:text-ink-soft/70"
                          />
                          {entry.suffix && (
                            <span aria-hidden="true" className="text-sm text-ink-soft">
                              {entry.suffix}
                            </span>
                          )}
                        </span>
                      )}
                      {included && (
                        <span className="tabular w-24 shrink-0 text-right text-sm text-ink-soft">
                          {share !== undefined ? (
                            <>
                              <span className="sr-only">Share: </span>
                              {formatMoney(share)}
                            </>
                          ) : draft.type === 'EQUAL' ? (
                            ''
                          ) : (
                            <span aria-hidden="true">—</span>
                          )}
                        </span>
                      )}
                    </li>
                  )
                })}
              </ul>
              <p
                aria-live="polite"
                className={cn('mt-2 min-h-5 text-sm', preview.problem || errors.participants ? 'font-semibold text-owe' : 'text-ink-soft')}
              >
                {errors.participants ?? preview.status ?? (preview.valid ? 'The shares add up to the total.' : '')}
              </p>
            </fieldset>

            <ChoiceChips
              label="Category"
              value={category}
              onChange={setCategory}
              options={CATEGORIES.map((c) => ({ value: c, label: CATEGORY_LABELS[c] }))}
            />
            <TextField
              label="Note (optional)"
              maxLength={500}
              value={note}
              onChange={(e) => setNote(e.target.value)}
              error={errors.note}
            />
            {/* An existing expense cannot be turned into a repeating one; make a new repeating expense instead. */}
            {!expense && (
              <>
                <ChoiceChips
                  label="Repeat"
                  value={repeat}
                  onChange={setRepeat}
                  options={alwaysRepeats ? REPEAT_OPTIONS.filter((o) => o.value !== 'NONE') : REPEAT_OPTIONS}
                />
                {repeating && (
                  <TextField
                    label="Ends on (optional)"
                    type="date"
                    value={endDate}
                    min={template?.startDate ?? date}
                    onChange={(e) => setEndDate(e.target.value)}
                    hint="Leave empty to keep it going until you pause or delete it."
                    error={errors.endDate ?? (touched ? (endError ?? undefined) : undefined)}
                  />
                )}
              </>
            )}
          </>
        )}

        <Button type="submit" loading={busy} fullWidth disabled={touched && !canSubmit}>
          {source ? 'Save changes' : repeating ? 'Add repeating expense' : 'Add expense'}
        </Button>
      </form>
    </Dialog>
  )
}
