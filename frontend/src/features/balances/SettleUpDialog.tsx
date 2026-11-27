import { useState } from 'react'
import { Button } from '../../components/Button'
import { ChoiceChips } from '../../components/ChoiceChips'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { MoneyField } from '../../components/MoneyField'
import { useToast } from '../../components/Toast'
import { ApiError } from '../../lib/api'
import { cn } from '../../lib/cn'
import { todayIso } from '../../lib/dates'
import { formatMoney } from '../../lib/money'
import type { CircleDetail } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { useRefreshLedger } from '../expenses/api'
import { settlementsApi } from './api'
import type { Balances, Debt } from './api'
import { paymentSentence, yoursFirst } from './wording'

interface SettleUpDialogProps {
  circle: CircleDetail
  balances: Balances
  /** The debt whose row was pressed, if the dialog was opened from one. */
  initial?: Debt
  onClose: () => void
}

function sameDebt(a: Debt, b: Debt): boolean {
  return a.from.id === b.from.id && a.to.id === b.to.id
}

/**
 * Records that one person paid another. It offers the payments Barabar suggests, or any
 * other payment the viewer is allowed to record: their own, or anyone's for an admin.
 *
 * Render it only while open, so each opening starts fresh.
 */
export function SettleUpDialog({ circle, balances, initial, onClose }: SettleUpDialogProps) {
  const refresh = useRefreshLedger(circle.id)
  const toast = useToast()
  const you = circle.yourMemberId
  const isAdmin = circle.yourRole === 'ADMIN'
  const people = balances.members
  // A member may record only payments they made or received, so only those are offered to them.
  const suggestions = yoursFirst(balances.debts.filter((d) => isAdmin || d.involvesYou))
  const firstOther = people.find((p) => p.memberId !== you)?.memberId ?? you

  const startAt = initial ? suggestions.findIndex((d) => sameDebt(d, initial)) : suggestions.length > 0 ? 0 : -1
  const start = startAt >= 0 ? suggestions[startAt] : undefined

  // One key for the life of this form: however many times it is submitted, at most one payment is recorded.
  const [idempotencyKey] = useState(() => crypto.randomUUID())
  /** The index of the chosen suggestion, or 'other' for a payment entered by hand. */
  const [choice, setChoice] = useState<number | 'other'>(start ? startAt : 'other')
  const [from, setFrom] = useState(start?.from.id ?? you)
  const [to, setTo] = useState(start?.to.id ?? firstOther)
  const [amountMinor, setAmountMinor] = useState<number | null>(start?.amountMinor ?? null)
  const [date, setDate] = useState(todayIso())
  const [note, setNote] = useState('')
  const [touched, setTouched] = useState(false)
  const [busy, setBusy] = useState(false)
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [formError, setFormError] = useState<string | null>(null)

  // Who can be on the receiving end, given the payer and what the viewer may record.
  const receiversFor = (payer: number) =>
    isAdmin || payer === you ? people.filter((p) => p.memberId !== payer) : people.filter((p) => p.memberId === you)

  function choose(next: number | 'other') {
    setChoice(next)
    if (next !== 'other') {
      const debt = suggestions[next]
      setFrom(debt.from.id)
      setTo(debt.to.id)
      setAmountMinor(debt.amountMinor)
    }
  }

  function changePayer(payer: number) {
    setFrom(payer)
    const allowed = receiversFor(payer)
    if (!allowed.some((p) => p.memberId === to)) setTo(allowed[0]?.memberId ?? you)
  }

  const owed = balances.debts.find((d) => d.from.id === from && d.to.id === to)?.amountMinor ?? 0
  const amountError = amountMinor === null || amountMinor <= 0 ? 'Enter an amount above ₹0.' : null
  const overBy = amountMinor !== null && amountMinor > owed ? amountMinor - owed : 0

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setTouched(true)
    setFormError(null)
    setErrors({})
    if (amountError || from === to) return
    setBusy(true)
    try {
      await settlementsApi.create(
        circle.id,
        { fromMemberId: from, toMemberId: to, amountMinor: amountMinor!, settledOn: date, note: note.trim() === '' ? null : note.trim() },
        idempotencyKey,
      )
      await refresh()
      toast.show('Payment recorded')
      onClose()
    } catch (error) {
      if (error instanceof ApiError && error.fieldErrors.length > 0) {
        setErrors(Object.fromEntries(error.fieldErrors.map((e) => [e.field, e.message])))
      } else {
        setFormError(messageOf(error))
      }
      setBusy(false)
    }
  }

  const personOptions = (list: typeof people) =>
    list.map((p) => ({ value: p.memberId, label: p.memberId === you ? 'You' : p.displayName }))

  return (
    <Dialog
      open
      onOpenChange={(open) => !open && onClose()}
      title="Settle up"
      description="This records a payment. It does not move money."
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-5">
        {formError && (
          <p role="alert" className="rounded-control border border-owe/30 bg-owe-wash px-3.5 py-3 text-sm">
            {formError}
          </p>
        )}

        {suggestions.length > 0 && (
          <fieldset className="flex flex-col">
            <legend className="mb-1.5 text-sm font-semibold text-ink">Which payment?</legend>
            <ul className="divide-y divide-line rounded-control border border-line bg-surface">
              {suggestions.map((debt, index) => (
                <li key={`${debt.from.id}-${debt.to.id}`}>
                  <label className="flex min-h-12 cursor-pointer items-center gap-3 px-3 py-2">
                    <input
                      type="radio"
                      name="payment"
                      checked={choice === index}
                      onChange={() => choose(index)}
                      className="size-5 shrink-0 accent-accent"
                    />
                    <span className="min-w-0 flex-1 truncate">{paymentSentence(debt.from, debt.to, you)}</span>
                    <span className="tabular shrink-0 text-ink-soft">{formatMoney(debt.amountMinor)}</span>
                  </label>
                </li>
              ))}
              <li>
                <label className="flex min-h-12 cursor-pointer items-center gap-3 px-3 py-2">
                  <input
                    type="radio"
                    name="payment"
                    checked={choice === 'other'}
                    onChange={() => choose('other')}
                    className="size-5 shrink-0 accent-accent"
                  />
                  <span>A different payment</span>
                </label>
              </li>
            </ul>
          </fieldset>
        )}

        {choice === 'other' && (
          <>
            <ChoiceChips label="Who paid?" value={from} onChange={changePayer} options={personOptions(people)} />
            <ChoiceChips label="Who was paid?" value={to} onChange={setTo} options={personOptions(receiversFor(from))} />
            {!isAdmin && (
              <p className="-mt-2 text-sm text-ink-soft">
                You can record payments you made or received. An admin can record one between two other people.
              </p>
            )}
            {(errors.fromMemberId || errors.toMemberId) && (
              <p role="alert" className="-mt-2 text-sm font-semibold text-owe">
                {errors.fromMemberId ?? errors.toMemberId}
              </p>
            )}
          </>
        )}

        <MoneyField
          label="Amount"
          valueMinor={amountMinor}
          onChange={setAmountMinor}
          error={errors.amountMinor ?? (touched ? (amountError ?? undefined) : undefined)}
        />
        <p
          aria-live="polite"
          className={cn('-mt-3 min-h-5 text-sm', overBy > 0 ? 'font-semibold text-accent-ink' : 'text-ink-soft')}
        >
          {amountMinor === null || amountMinor <= 0
            ? ''
            : overBy === 0
              ? amountMinor === owed
                ? 'Settles this debt in full.'
                : `Leaves ${formatMoney(owed - amountMinor)} still to pay.`
              : owed === 0
                ? 'Nothing is owed in this direction right now, so the whole amount will show as owed back.'
                : `That is ${formatMoney(overBy)} more than the ${formatMoney(owed)} owed. The extra will show as owed back.`}
        </p>

        <TextField
          label="Date"
          type="date"
          value={date}
          max={todayIso()}
          min="2000-01-01"
          onChange={(e) => setDate(e.target.value)}
          error={errors.settledOn}
        />
        <TextField
          label="Note (optional)"
          placeholder="UPI, cash…"
          maxLength={200}
          value={note}
          onChange={(e) => setNote(e.target.value)}
          error={errors.note}
        />

        <Button type="submit" loading={busy} fullWidth disabled={touched && amountError !== null}>
          Record payment
        </Button>
      </form>
    </Dialog>
  )
}
