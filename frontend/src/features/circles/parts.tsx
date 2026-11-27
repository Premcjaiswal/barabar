import { Heart, House, Plane, ShoppingCart, Sparkles, Sun, Ticket, Utensils } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import { createElement, useState } from 'react'
import type { ReactNode } from 'react'
import { Button } from '../../components/Button'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { Seal } from '../../components/primitives'
import type { SealTone } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { cn } from '../../lib/cn'
import { formatDate } from '../../lib/dates'
import { CIRCLE_ICONS } from './api'
import type { CircleIcon, CreatedInvitation } from './api'
import { messageOf } from './helpers'

const icons: Record<CircleIcon, { icon: LucideIcon; label: string }> = {
  sun: { icon: Sun, label: 'Sun' },
  home: { icon: House, label: 'Home' },
  plate: { icon: Utensils, label: 'Food' },
  plane: { icon: Plane, label: 'Travel' },
  heart: { icon: Heart, label: 'Heart' },
  spark: { icon: Sparkles, label: 'Spark' },
  cart: { icon: ShoppingCart, label: 'Shopping' },
  ticket: { icon: Ticket, label: 'Ticket' },
}

const tones: SealTone[] = ['clay', 'sage', 'sand', 'rose']

/** A circle's stamp: its icon on a tone picked from its id, so each circle keeps one colour. */
export function CircleSeal({ icon, id, size = 'md' }: { icon: string; id: number; size?: 'sm' | 'md' }) {
  const known = (icons as Record<string, { icon: LucideIcon } | undefined>)[icon]
  return (
    <Seal tone={tones[id % tones.length]} size={size}>
      {createElement(known?.icon ?? Sun, { className: size === 'md' ? 'size-5' : 'size-4', strokeWidth: 1.5 })}
    </Seal>
  )
}

/** A small label such as "Admin" or "You". */
export function Chip({ children, tone = 'plain' }: { children: ReactNode; tone?: 'plain' | 'accent' }) {
  return (
    <span
      className={cn(
        'rounded-full px-2 py-0.5 text-xs font-semibold',
        tone === 'accent' ? 'bg-accent-wash text-accent-ink' : 'bg-sunken text-ink-soft',
      )}
    >
      {children}
    </span>
  )
}

interface IconPickerProps {
  value: string
  onChange: (icon: CircleIcon) => void
}

/** Chooses a circle's icon. A radio group, so arrow keys move between the choices. */
export function IconPicker({ value, onChange }: IconPickerProps) {
  return (
    <fieldset className="flex flex-col gap-1.5">
      <legend className="mb-1.5 text-sm font-semibold text-ink">Icon</legend>
      <div className="flex flex-wrap gap-2">
        {CIRCLE_ICONS.map((key) => {
          const { icon: Icon, label } = icons[key]
          const selected = key === value
          return (
            <label
              key={key}
              className={cn(
                'flex size-11 cursor-pointer items-center justify-center rounded-full border transition-colors duration-150',
                'has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent',
                selected ? 'border-accent bg-accent-wash text-accent-ink' : 'border-line bg-surface text-ink-soft hover:bg-sunken',
              )}
            >
              <input
                type="radio"
                name="circle-icon"
                value={key}
                checked={selected}
                onChange={() => onChange(key)}
                className="sr-only"
                aria-label={label}
              />
              <Icon aria-hidden="true" className="size-5" strokeWidth={1.5} />
            </label>
          )
        })}
      </div>
    </fieldset>
  )
}

interface ConfirmDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  children: ReactNode
  confirmLabel: string
  destructive?: boolean
  /** When set, the user must type this exact text before the confirm button works. */
  requireText?: string
  onConfirm: () => Promise<unknown>
}

/**
 * Asks before doing something that matters. Stays open and shows the reason if the action
 * fails; closes itself when it succeeds. The confirm button is never focused first.
 */
export function ConfirmDialog({
  open,
  onOpenChange,
  title,
  children,
  confirmLabel,
  destructive = false,
  requireText,
  onConfirm,
}: ConfirmDialogProps) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [typed, setTyped] = useState('')

  function close(next: boolean) {
    if (!next) {
      setError(null)
      setTyped('')
    }
    onOpenChange(next)
  }

  async function confirm() {
    setBusy(true)
    setError(null)
    try {
      await onConfirm()
      close(false)
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={close}
      title={title}
      footer={
        <>
          <Button variant="secondary" onClick={() => close(false)}>
            Cancel
          </Button>
          <Button
            variant={destructive ? 'destructive' : 'primary'}
            onClick={confirm}
            loading={busy}
            disabled={requireText !== undefined && typed !== requireText}
          >
            {confirmLabel}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-4">
        <div className="text-ink">{children}</div>
        {requireText !== undefined && (
          <TextField
            label={`Type "${requireText}" to confirm`}
            value={typed}
            onChange={(e) => setTyped(e.target.value)}
            autoComplete="off"
          />
        )}
        {error && (
          <p role="alert" className="rounded-control border border-owe/30 bg-owe-wash px-3.5 py-3 text-sm text-ink">
            {error}
          </p>
        )}
      </div>
    </Dialog>
  )
}

/** Shows a freshly made invite link, which the server hands out only once, with Copy and Share. */
export function InviteLink({ invitation, name }: { invitation: CreatedInvitation; name: string }) {
  const toast = useToast()
  const canShare = typeof navigator !== 'undefined' && typeof navigator.share === 'function'

  async function copy() {
    try {
      await navigator.clipboard.writeText(invitation.inviteUrl)
      toast.show('Link copied')
    } catch {
      toast.show("Couldn't copy. Select the link and copy it yourself.")
    }
  }

  async function share() {
    try {
      await navigator.share({ title: 'Join my circle on Barabar', url: invitation.inviteUrl })
    } catch {
      // The person closed the share sheet; nothing to report.
    }
  }

  return (
    <div className="flex flex-col gap-3">
      <TextField
        label={`Invite link for ${name}`}
        value={invitation.inviteUrl}
        readOnly
        onFocus={(e) => e.target.select()}
        hint={`Send it to ${name} only. It works once, until ${formatDate(invitation.expiresAt)}.`}
      />
      <div className="flex flex-wrap gap-2">
        <Button onClick={copy}>Copy link</Button>
        {canShare && (
          <Button variant="secondary" onClick={share}>
            Share
          </Button>
        )}
      </div>
    </div>
  )
}
