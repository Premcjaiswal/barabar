import { Plus, Sun, Home as HomeIcon } from 'lucide-react'
import { useState } from 'react'
import type { ReactNode } from 'react'
import { Button } from '../../components/Button'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { MoneyField } from '../../components/MoneyField'
import { Amount, Card, EmptyState, ErrorState, LedgerRow, Seal, Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { formatMoney } from '../../lib/money'

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-4">
      <h2 className="text-2xl leading-[30px]">{title}</h2>
      {children}
    </section>
  )
}

const swatches = [
  'paper', 'surface', 'sunken', 'line', 'ink', 'ink-soft', 'accent', 'accent-ink',
  'accent-wash', 'owed', 'owed-wash', 'owe', 'owe-wash', 'charcoal',
]

/**
 * A development-only page that shows every design-system component in each of its states.
 * It is not part of the product and is excluded from production builds.
 */
export default function ComponentGallery() {
  const toast = useToast()
  const [dialogOpen, setDialogOpen] = useState(false)
  const [amount, setAmount] = useState<number | null>(120050)
  const [name, setName] = useState('')
  const [busy, setBusy] = useState(false)

  function pretendToSave() {
    setBusy(true)
    window.setTimeout(() => {
      setBusy(false)
      toast.show('Saved')
    }, 1200)
  }

  return (
    <div className="flex flex-col gap-12">
      <header className="flex flex-col gap-2">
        <p className="text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">Development only</p>
        <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Components</h1>
        <p className="max-w-prose text-ink-soft">Every building block of the interface, in each of its states.</p>
      </header>

      <Section title="Colour">
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
          {swatches.map((name) => (
            <div key={name} className="flex flex-col gap-1.5">
              <div
                className="h-14 rounded-control border border-line"
                style={{ backgroundColor: `var(--color-${name})` }}
              />
              <span className="text-xs font-semibold text-ink-soft">{name}</span>
            </div>
          ))}
        </div>
      </Section>

      <Section title="Type">
        <Card className="flex flex-col gap-3 px-5 py-5 sm:px-6">
          <p className="font-display text-[38px] leading-[42px] sm:text-[56px] sm:leading-[60px]">Kept even.</p>
          <p className="font-display text-4xl leading-[42px]">Page title</p>
          <p className="font-display text-2xl leading-[30px]">Section heading</p>
          <p className="tabular font-display text-[40px] leading-[44px]">{formatMoney(1618500)}</p>
          <p>Body text in Hanken Grotesk. Plain, warm and brief.</p>
          <p className="text-sm font-semibold">Label and button text</p>
          <p className="text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">Overline</p>
        </Card>
      </Section>

      <Section title="Buttons">
        <div className="flex flex-wrap gap-3">
          <Button icon={<Plus aria-hidden="true" className="size-4" />}>Primary</Button>
          <Button variant="secondary">Secondary</Button>
          <Button variant="quiet">Quiet</Button>
          <Button variant="destructive">Destructive</Button>
        </div>
        <div className="flex flex-wrap gap-3">
          <Button loading>Saving</Button>
          <Button disabled>Disabled</Button>
          <Button variant="secondary" loading={busy} onClick={pretendToSave}>
            Click to save
          </Button>
        </div>
      </Section>

      <Section title="Fields">
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField
            label="Your name"
            placeholder="Asha Rao"
            value={name}
            onChange={(e) => setName(e.target.value)}
            hint="Shown to people in your circles."
          />
          <TextField label="Email" defaultValue="asha@" error="Enter a full email address." />
          <MoneyField label="Amount" valueMinor={amount} onChange={setAmount} hint={`Paise: ${amount ?? 'none'}`} />
          <TextField label="Disabled" defaultValue="Can't change this" disabled />
        </div>
      </Section>

      <Section title="Ledger rows, amounts and seals">
        <Card className="divide-y divide-line px-5 py-1 sm:px-6">
          <LedgerRow
            leading={<Seal tone="clay"><Sun className="size-5" strokeWidth={1.5} /></Seal>}
            label="Goa 2026"
            detail="4 people"
            value={<Amount minor={1408500} kind="balance" />}
          />
          <LedgerRow
            leading={<Seal tone="sage"><HomeIcon className="size-5" strokeWidth={1.5} /></Seal>}
            label="Flat 4B"
            detail="4 people"
            value={<Amount minor={-161250} kind="balance" />}
          />
          <LedgerRow leading={<Seal tone="sand">ST</Seal>} label="Sunday table" detail="3 people" value={<Amount minor={0} kind="balance" />} />
          <LedgerRow leading={<Seal pending>R</Seal>} label="Rohit" detail="Not joined yet" value={<Amount minor={480000} />} />
        </Card>
      </Section>

      <Section title="Loading">
        <Card className="flex flex-col gap-3 px-5 py-5 sm:px-6">
          <Skeleton className="h-9 w-2/3" />
          <Skeleton className="h-5 w-full" />
          <Skeleton className="h-5 w-4/5" />
        </Card>
      </Section>

      <Section title="Empty and error states">
        <EmptyState title="No circles yet" action={<Button onClick={() => toast.show('This is only a sample')}>Sample action</Button>}>
          A circle is a group you share costs with: a trip, a flat, a regular dinner.
        </EmptyState>
        <ErrorState title="We couldn't load this." onRetry={() => toast.show('Retried')}>
          Check your connection and try again.
        </ErrorState>
      </Section>

      <Section title="Dialog and toast">
        <div className="flex flex-wrap gap-3">
          <Button variant="secondary" onClick={() => setDialogOpen(true)}>
            Open dialog
          </Button>
          <Button variant="secondary" onClick={() => toast.show('Expense deleted', { label: 'Undo', onClick: () => toast.show('Restored') })}>
            Show toast with undo
          </Button>
        </div>
        <Dialog
          open={dialogOpen}
          onOpenChange={setDialogOpen}
          title="A sample dialog"
          description="Centred on larger screens, a bottom sheet on phones."
          footer={
            <>
              <Button variant="secondary" onClick={() => setDialogOpen(false)}>
                Cancel
              </Button>
              <Button onClick={() => setDialogOpen(false)}>Done</Button>
            </>
          }
        >
          <div className="flex flex-col gap-4">
            <TextField label="First field" placeholder="Focus starts inside the dialog" />
            <TextField label="Second field" placeholder="Tab stays inside until it closes" />
          </div>
        </Dialog>
      </Section>
    </div>
  )
}
