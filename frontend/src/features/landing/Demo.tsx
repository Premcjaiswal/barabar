import { useId, useMemo, useState } from 'react'
import { ChoiceChips } from '../../components/ChoiceChips'
import { Amount, LedgerRow, Seal } from '../../components/primitives'
import { cn } from '../../lib/cn'
import { netBalances, simplify } from '../../lib/debts'
import { formatMoney } from '../../lib/money'
import { split } from '../../lib/split'
import { DEMO_EXPENSES, DEMO_PEOPLE, demoLedger, demoName } from './demoLedger'
import type { DemoExpenseKey, VillaSplit } from './demoLedger'

const VILLA_OPTIONS: ReadonlyArray<{ value: VillaSplit; label: string }> = [
  { value: 'equal', label: 'Equally' },
  { value: 'shares', label: 'By shares' },
]

/** A checkbox drawn as a ledger tick-box. The real input stays, so it works by keyboard and is announced properly. */
function Include({ checked, onChange, labelledBy }: { checked: boolean; onChange: (next: boolean) => void; labelledBy: string }) {
  return (
    <span className="relative mt-0.5 inline-flex size-6 shrink-0">
      <input
        type="checkbox"
        checked={checked}
        onChange={(e) => onChange(e.target.checked)}
        aria-labelledby={labelledBy}
        className="peer absolute inset-0 size-full cursor-pointer opacity-0"
      />
      <span
        aria-hidden="true"
        className={cn(
          'pointer-events-none flex size-6 items-center justify-center rounded-md border transition-colors duration-150',
          'peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-accent',
          checked ? 'border-accent bg-accent text-surface' : 'border-ink-soft bg-surface',
        )}
      >
        {checked && (
          <svg viewBox="0 0 16 16" className="size-4" fill="none" stroke="currentColor" strokeWidth="2.25" strokeLinecap="round" strokeLinejoin="round">
            <path d="M3.5 8.5l3 3 6-7" />
          </svg>
        )}
      </span>
    </span>
  )
}

/**
 * The example on the landing page. The visitor adds and removes three expenses and changes
 * how one is split; the balances and "who pays whom" follow at once, worked out in the
 * browser by the same arithmetic as the app. Nothing is sent anywhere or saved.
 */
export function Demo() {
  const id = useId()
  const [included, setIncluded] = useState<ReadonlySet<DemoExpenseKey>>(() => new Set<DemoExpenseKey>(['villa', 'dinner', 'train']))
  const [villaSplit, setVillaSplit] = useState<VillaSplit>('equal')

  const { net, payments, villaShares } = useMemo(() => {
    const ledger = demoLedger(included, villaSplit)
    const balances = netBalances(ledger)
    const villa = demoLedger(new Set<DemoExpenseKey>(['villa']), villaSplit)[0]
    return {
      net: balances,
      payments: simplify(balances),
      villaShares: split(villa.amountMinor, villa.splitType, villa.participants),
    }
  }, [included, villaSplit])

  function toggle(key: DemoExpenseKey, on: boolean) {
    setIncluded((current) => {
      const next = new Set(current)
      if (on) next.add(key)
      else next.delete(key)
      return next
    })
  }

  const total = DEMO_EXPENSES.filter((e) => included.has(e.key)).reduce((sum, e) => sum + e.amountMinor, 0)

  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,0.9fr)] lg:gap-8">
      <section aria-labelledby={`${id}-expenses`} className="rounded-card border border-line bg-surface px-5 py-5 sm:px-6">
        <div className="flex items-baseline justify-between gap-3">
          <h3 id={`${id}-expenses`} className="font-display text-2xl leading-[30px]">
            A weekend in Goa
          </h3>
          <span className="tabular text-sm text-ink-soft">{formatMoney(total)} in all</span>
        </div>
        <p className="mt-1 text-sm text-ink-soft">Asha, Rohit, Meera and Kabir. Tick an expense to count it.</p>

        <ul className="mt-3 divide-y divide-line">
          {DEMO_EXPENSES.map((expense) => {
            const on = included.has(expense.key)
            const labelId = `${id}-${expense.key}`
            return (
              <li key={expense.key} className="py-4">
                <div className="flex items-start gap-3">
                  <Include checked={on} onChange={(next) => toggle(expense.key, next)} labelledBy={labelId} />
                  <div className="min-w-0 flex-1">
                    <div className="flex items-baseline gap-3">
                      <span id={labelId} className="min-w-0 text-ink">
                        {expense.description}
                      </span>
                      <span aria-hidden="true" className="leader" />
                      <Amount minor={expense.amountMinor} className="font-semibold" />
                    </div>
                    <p className="text-sm text-ink-soft">
                      {demoName(expense.paidByMemberId)} paid · shared by {expense.among}
                    </p>
                  </div>
                </div>

                {expense.key === 'villa' && on && (
                  <div className="mt-3 pl-9">
                    <ChoiceChips label="Split the villa" value={villaSplit} onChange={setVillaSplit} options={VILLA_OPTIONS} />
                    <p className="mt-2 text-sm text-ink-soft">
                      {villaSplit === 'shares'
                        ? 'Asha and Rohit took the bigger room: one and a half shares each. '
                        : 'Everyone pays the same. '}
                      {villaShares.map((s) => `${demoName(s.memberId)} ${formatMoney(s.shareMinor)}`).join(', ')}.
                    </p>
                  </div>
                )}
              </li>
            )
          })}
        </ul>
      </section>

      {/* Announced politely when it changes, so a screen reader user hears the effect of each tick. */}
      <section aria-labelledby={`${id}-result`} aria-live="polite" className="rounded-card bg-charcoal px-5 py-5 text-surface sm:px-6">
        <h3 id={`${id}-result`} className="font-display text-2xl leading-[30px]">
          Who pays whom
        </h3>
        {payments.length === 0 ? (
          <p className="mt-3 text-surface/80">{total === 0 ? 'Nothing to split yet. Tick an expense.' : 'Everyone is square.'}</p>
        ) : (
          <ol className="mt-3 divide-y divide-surface/15">
            {payments.map((p) => (
              <li key={`${p.fromMemberId}-${p.toMemberId}`} className="flex items-baseline justify-between gap-3 py-3">
                <span>
                  {demoName(p.fromMemberId)} pays {demoName(p.toMemberId)}
                </span>
                <span className="tabular whitespace-nowrap font-semibold">{formatMoney(p.amountMinor)}</span>
              </li>
            ))}
          </ol>
        )}
        <p className="mt-2 text-sm text-surface/70">
          {payments.length === 0
            ? ''
            : `${payments.length === 1 ? 'One payment settles' : `${payments.length} payments settle`} everything.`}
        </p>

        <div className="mt-5 rounded-control bg-surface px-4 py-1 text-ink">
          <h4 className="sr-only">Each person's balance</h4>
          <div className="divide-y divide-line">
            {DEMO_PEOPLE.map((person) => {
              const amount = net.get(person.id) ?? 0
              return (
                <LedgerRow
                  key={person.id}
                  leading={
                    <Seal tone={amount > 0 ? 'sage' : amount < 0 ? 'rose' : 'sand'} size="sm">
                      {person.name[0]}
                    </Seal>
                  }
                  label={person.name}
                  detail={amount > 0 ? 'gets back' : amount < 0 ? 'owes' : 'is square'}
                  value={<Amount minor={amount} kind="balance" />}
                />
              )
            })}
          </div>
        </div>
      </section>
    </div>
  )
}
