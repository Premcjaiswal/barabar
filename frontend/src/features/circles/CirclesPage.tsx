import { ChevronRight, Plus } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Button } from '../../components/Button'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { Amount, Card, EmptyState, ErrorState, Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { ApiError } from '../../lib/api'
import { tokenFrom } from '../auth/formHelpers'
import { circlesApi, useCircles, useRefreshCircles } from './api'
import type { CircleIcon, CircleSummary } from './api'
import { messageOf } from './helpers'
import { CircleSeal, IconPicker } from './parts'

export function CircleRow({ circle }: { circle: CircleSummary }) {
  return (
    <Link
      to={`/circles/${circle.id}`}
      className="flex items-center gap-3 px-5 py-4 transition-colors duration-150 hover:bg-sunken/60 sm:px-6"
    >
      <CircleSeal icon={circle.icon} id={circle.id} />
      <div className="min-w-0 flex-1">
        <div className="truncate text-base font-semibold text-ink">{circle.name}</div>
        <div className="truncate text-sm text-ink-soft">
          {circle.memberCount === 1 ? 'Just you' : `${circle.memberCount} people`}
        </div>
      </div>
      {circle.yourNetMinor === 0 ? (
        <span className="shrink-0 text-sm text-ink-soft">settled</span>
      ) : (
        <span className="shrink-0 text-right text-sm">
          <span className="block text-ink-soft">{circle.yourNetMinor > 0 ? "you're owed" : "you owe"}</span>
          <Amount minor={Math.abs(circle.yourNetMinor)} className={circle.yourNetMinor > 0 ? "font-semibold text-owed" : "font-semibold text-owe"} />
        </span>
      )}
      <ChevronRight aria-hidden="true" className="size-5 shrink-0 text-ink-soft" strokeWidth={1.5} />
    </Link>
  )
}

export function NewCircleDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  const navigate = useNavigate()
  const refresh = useRefreshCircles()
  const toast = useToast()
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [icon, setIcon] = useState<CircleIcon>('sun')
  const [busy, setBusy] = useState(false)
  const [nameError, setNameError] = useState<string | null>(null)
  const [formError, setFormError] = useState<string | null>(null)

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setFormError(null)
    if (name.trim() === '') {
      setNameError('Give the circle a name.')
      return
    }
    setBusy(true)
    try {
      const created = await circlesApi.create({ name, description: description || undefined, icon })
      await refresh()
      toast.show('Circle created')
      navigate(`/circles/${created.id}`)
    } catch (error) {
      const fieldMessage = error instanceof ApiError ? error.fieldMessage('name') : undefined
      if (fieldMessage) setNameError(fieldMessage)
      else setFormError(messageOf(error))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={onOpenChange}
      title="New circle"
      description="A circle is a group you share costs with: a trip, a flat, a regular dinner."
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        {formError && (
          <p role="alert" className="rounded-control border border-owe/30 bg-owe-wash px-3.5 py-3 text-sm">
            {formError}
          </p>
        )}
        <TextField
          label="Name"
          placeholder="Goa 2026"
          maxLength={60}
          value={name}
          onChange={(e) => {
            setName(e.target.value)
            setNameError(null)
          }}
          error={nameError ?? undefined}
        />
        <TextField
          label="Description (optional)"
          maxLength={200}
          value={description}
          onChange={(e) => setDescription(e.target.value)}
        />
        <IconPicker value={icon} onChange={setIcon} />
        <Button type="submit" loading={busy} fullWidth className="mt-2">
          Create circle
        </Button>
      </form>
    </Dialog>
  )
}

export function InviteLinkDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  const navigate = useNavigate()
  const [link, setLink] = useState('')
  const [error, setError] = useState<string | null>(null)

  function submit(event: React.FormEvent) {
    event.preventDefault()
    const hashAt = link.indexOf('#')
    const token = hashAt >= 0 ? tokenFrom(link.slice(hashAt).trim()) : null
    if (!token) {
      setError("That doesn't look like a Barabar invite link. Paste the whole link.")
      return
    }
    navigate(`/join#t=${token}`)
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange} title="Join with an invite link">
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <TextField
          label="Invite link"
          placeholder="Paste the link you were sent"
          value={link}
          onChange={(e) => {
            setLink(e.target.value)
            setError(null)
          }}
          error={error ?? undefined}
          autoComplete="off"
        />
        <Button type="submit" fullWidth>
          Continue
        </Button>
      </form>
    </Dialog>
  )
}

export function CirclesPage() {
  const circles = useCircles()
  const [creating, setCreating] = useState(false)
  const [joining, setJoining] = useState(false)

  return (
    <div className="flex flex-col gap-6">
      <header className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Circles</h1>
        <Button onClick={() => setCreating(true)} icon={<Plus aria-hidden="true" className="size-4" />}>
          New circle
        </Button>
      </header>

      {circles.isPending ? (
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6" aria-busy="true">
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
          <Skeleton className="h-10 w-3/5" />
        </Card>
      ) : circles.isError ? (
        <ErrorState title="We couldn't load your circles." onRetry={() => circles.refetch()} retrying={circles.isFetching}>
          {messageOf(circles.error)}
        </ErrorState>
      ) : circles.data.length === 0 ? (
        <EmptyState title="No circles yet" action={<Button onClick={() => setCreating(true)}>Start your first circle</Button>}>
          A circle is a group you share costs with: a trip, a flat, a regular dinner.
        </EmptyState>
      ) : (
        <Card className="divide-y divide-line overflow-hidden">
          {circles.data.map((circle) => (
            <CircleRow key={circle.id} circle={circle} />
          ))}
        </Card>
      )}

      <p className="text-sm text-ink-soft">
        Have an invite link?{' '}
        <button
          type="button"
          onClick={() => setJoining(true)}
          className="rounded-sm font-semibold text-accent-ink underline underline-offset-4"
        >
          Join a circle
        </button>
      </p>

      <NewCircleDialog open={creating} onOpenChange={setCreating} />
      <InviteLinkDialog open={joining} onOpenChange={setJoining} />
    </div>
  )
}
