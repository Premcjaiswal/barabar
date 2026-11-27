import { ChevronRight, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { Button } from '../../components/Button'
import { Amount, Card, ErrorState, LedgerRow, Skeleton } from '../../components/primitives'
import { Switch } from '../../components/Switch'
import { useToast } from '../../components/Toast'
import { cn } from '../../lib/cn'
import { formatDate } from '../../lib/dates'
import { formatMoney } from '../../lib/money'
import { circlesApi } from '../circles/api'
import type { CircleDetail } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { ConfirmDialog } from '../circles/parts'
import { useRefreshLedger } from '../expenses/api'
import { settlementsApi, useBalances, useSettlements } from './api'
import type { Balances, Debt, Settlement } from './api'
import { SettleUpDialog } from './SettleUpDialog'
import { paymentSentence, yoursFirst } from './wording'

/** The viewer's own position in the circle, as the headline of the panel. */
function YourPosition({ netMinor }: { netMinor: number }) {
  if (netMinor === 0) {
    return (
      <div>
        <p className="font-display text-[32px] leading-[38px] text-ink">You're all square</p>
        <p className="mt-1 text-sm text-ink-soft">You don't owe anything here, and nobody owes you.</p>
      </div>
    )
  }
  return (
    <div>
      <p className="text-sm font-semibold text-ink-soft">{netMinor > 0 ? "In this circle you're owed" : 'In this circle you owe'}</p>
      <p className={cn('tabular font-display text-[40px] leading-[46px]', netMinor > 0 ? 'text-owed' : 'text-owe')}>
        {formatMoney(Math.abs(netMinor))}
      </p>
    </div>
  )
}

function DebtRow({ debt, yourMemberId, onSettle }: { debt: Debt; yourMemberId: number; onSettle?: () => void }) {
  const sentence = paymentSentence(debt.from, debt.to, yourMemberId)
  const tone = debt.to.id === yourMemberId ? 'text-owed' : debt.from.id === yourMemberId ? 'text-owe' : 'text-ink'
  const row = (
    <LedgerRow wrap label={sentence} value={<Amount minor={debt.amountMinor} className={cn('font-semibold', tone)} />} />
  )
  if (!onSettle) return <li>{row}</li>
  return (
    <li>
      <button
        type="button"
        onClick={onSettle}
        aria-label={`Settle: ${sentence} ${formatMoney(debt.amountMinor)}`}
        className="-mx-2 flex w-[calc(100%+1rem)] items-center gap-1 rounded-control px-2 text-left transition-colors duration-150 hover:bg-sunken/60"
      >
        <span className="min-w-0 flex-1">{row}</span>
        <ChevronRight aria-hidden="true" className="size-4 shrink-0 text-ink-soft" strokeWidth={1.5} />
      </button>
    </li>
  )
}

type Open = { kind: 'settle'; debt?: Debt } | { kind: 'delete'; settlement: Settlement }

/**
 * A circle's balances: where the viewer stands, who pays whom, the simplify-debts setting,
 * everyone's position, and the payments recorded so far.
 */
export function BalanceSection({ circle }: { circle: CircleDetail }) {
  const balances = useBalances(circle.id)
  const settlements = useSettlements(circle.id)
  const refresh = useRefreshLedger(circle.id)
  const toast = useToast()
  const [open, setOpen] = useState<Open | null>(null)
  const [switching, setSwitching] = useState(false)
  const you = circle.yourMemberId
  const isAdmin = circle.yourRole === 'ADMIN'

  async function setSimplify(next: boolean) {
    setSwitching(true)
    try {
      await circlesApi.update(circle.id, { simplifyDebts: next, version: circle.version })
      toast.show(next ? 'Debts are now simplified' : 'Debts are now shown pair by pair')
    } catch (error) {
      toast.show(messageOf(error))
    } finally {
      // Refresh either way: after a failure the page may be showing an out-of-date circle.
      await refresh()
      setSwitching(false)
    }
  }

  async function restore(settlement: Settlement) {
    try {
      await settlementsApi.restore(circle.id, settlement.id)
      await refresh()
      toast.show('Payment restored')
    } catch (error) {
      toast.show(messageOf(error))
    }
  }

  async function remove(settlement: Settlement) {
    await settlementsApi.remove(circle.id, settlement.id)
    await refresh()
    toast.show('Payment deleted', { label: 'Undo', onClick: () => void restore(settlement) })
  }

  const heading = (
    <h2 id="balances-heading" className="text-2xl leading-[30px]">
      Balances
    </h2>
  )

  if (balances.isPending) {
    return (
      <section className="flex flex-col gap-4" aria-labelledby="balances-heading">
        {heading}
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6" aria-busy="true">
          <Skeleton className="h-10 w-1/2" />
          <Skeleton className="h-6 w-full" />
          <Skeleton className="h-6 w-2/3" />
        </Card>
      </section>
    )
  }
  if (balances.isError) {
    return (
      <section className="flex flex-col gap-4" aria-labelledby="balances-heading">
        {heading}
        <ErrorState title="We couldn't load the balances." onRetry={() => balances.refetch()} retrying={balances.isFetching}>
          {messageOf(balances.error)}
        </ErrorState>
      </section>
    )
  }

  const data: Balances = balances.data
  const debts = yoursFirst(data.debts)
  const recorded = settlements.data?.pages.flatMap((page) => page.items) ?? []
  const recordedTotal = settlements.data?.pages[0]?.totalItems ?? 0
  // Shown once someone has a balance: until then every line would read zero.
  const anyBalance = data.members.some((m) => m.netMinor !== 0)

  return (
    <section className="flex flex-col gap-4" aria-labelledby="balances-heading">
      {heading}
      <Card className="flex flex-col gap-6 px-5 py-5">
        <YourPosition netMinor={data.yourNetMinor} />

        <div>
          <h3 className="text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">Who pays whom</h3>
          {debts.length === 0 ? (
            <p className="mt-2 text-ink">Everyone is square.</p>
          ) : (
            <ul className="divide-y divide-line">
              {debts.map((debt) => (
                <DebtRow
                  key={`${debt.from.id}-${debt.to.id}`}
                  debt={debt}
                  yourMemberId={you}
                  // A member can record only their own payments; an admin can record anyone's.
                  onSettle={isAdmin || debt.involvesYou ? () => setOpen({ kind: 'settle', debt }) : undefined}
                />
              ))}
            </ul>
          )}
          <Button
            variant={debts.length > 0 ? 'primary' : 'secondary'}
            fullWidth
            className="mt-4"
            onClick={() => setOpen({ kind: 'settle' })}
          >
            {debts.length > 0 ? 'Settle up' : 'Record a payment'}
          </Button>
        </div>

        <div className="border-t border-line pt-5">
          {isAdmin ? (
            <Switch
              label="Simplify debts"
              description={
                data.simplifyDebts
                  ? 'On: debts are combined so the circle needs as few payments as possible.'
                  : 'Off: each debt is shown between the two people it arose between.'
              }
              checked={data.simplifyDebts}
              onChange={(next) => void setSimplify(next)}
              busy={switching}
            />
          ) : (
            <p className="text-sm text-ink-soft">
              <span className="font-semibold text-ink">Simplify debts is {data.simplifyDebts ? 'on' : 'off'}.</span>{' '}
              {data.simplifyDebts
                ? 'Debts are combined so the circle needs as few payments as possible.'
                : 'Each debt is shown between the two people it arose between.'}{' '}
              An admin can change this.
            </p>
          )}
        </div>

        {anyBalance && (
          <div className="border-t border-line pt-5">
            <h3 className="text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">Where everyone stands</h3>
            <div className="divide-y divide-line">
              {data.members.map((member) => (
                <LedgerRow
                  key={member.memberId}
                  wrap
                  label={member.memberId === you ? 'You' : member.displayName}
                  detail={member.active ? undefined : 'No longer in the circle'}
                  value={<Amount minor={member.netMinor} kind="balance" />}
                />
              ))}
            </div>
          </div>
        )}

        {settlements.isError && (
          <ErrorState title="We couldn't load the recorded payments." onRetry={() => settlements.refetch()} retrying={settlements.isFetching}>
            {messageOf(settlements.error)}
          </ErrorState>
        )}
        {recorded.length > 0 && (
          <div className="border-t border-line pt-5">
            <h3 className="text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">Payments recorded</h3>
            <ul className="divide-y divide-line">
              {recorded.map((settlement) => {
                const sentence = paymentSentence(settlement.from, settlement.to, you, 'past')
                return (
                  <li key={settlement.id} className="flex items-center gap-1">
                    <div className="min-w-0 flex-1">
                      <LedgerRow
                        wrap
                        label={sentence}
                        detail={[formatDate(settlement.settledOn), settlement.note].filter(Boolean).join(' · ')}
                        value={<Amount minor={settlement.amountMinor} />}
                      />
                    </div>
                    {settlement.canDelete && (
                      <button
                        type="button"
                        onClick={() => setOpen({ kind: 'delete', settlement })}
                        aria-label={`Delete payment: ${sentence} ${formatMoney(settlement.amountMinor)}`}
                        className="-mr-2 inline-flex size-11 shrink-0 items-center justify-center rounded-full text-ink-soft transition-colors duration-150 hover:bg-owe-wash hover:text-owe"
                      >
                        <Trash2 aria-hidden="true" className="size-4" strokeWidth={1.5} />
                      </button>
                    )}
                  </li>
                )
              })}
            </ul>
            {settlements.hasNextPage && (
              <Button
                variant="secondary"
                fullWidth
                className="mt-3"
                onClick={() => void settlements.fetchNextPage()}
                loading={settlements.isFetchingNextPage}
              >
                Load more ({recordedTotal - recorded.length} left)
              </Button>
            )}
          </div>
        )}
      </Card>

      {open?.kind === 'settle' && (
        <SettleUpDialog circle={circle} balances={data} initial={open.debt} onClose={() => setOpen(null)} />
      )}
      {open?.kind === 'delete' && (
        <ConfirmDialog
          open
          onOpenChange={(isOpen) => !isOpen && setOpen(null)}
          title="Delete this payment?"
          confirmLabel="Delete payment"
          destructive
          onConfirm={() => remove(open.settlement)}
        >
          {paymentSentence(open.settlement.from, open.settlement.to, you, 'past')}{' '}
          {formatMoney(open.settlement.amountMinor)} on {formatDate(open.settlement.settledOn)}. Deleting the record
          puts that amount back into the balances.
        </ConfirmDialog>
      )}
    </section>
  )
}
