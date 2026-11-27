import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { NotFoundContent } from '../../app/SystemPages'
import { Button } from '../../components/Button'
import { TextField } from '../../components/Field'
import { Card, ErrorState, Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { ApiError } from '../../lib/api'
import { circlesApi, useCircle, useRefreshCircles } from './api'
import type { CircleDetail, CircleIcon } from './api'
import { messageOf } from './helpers'
import { ConfirmDialog, IconPicker } from './parts'

function DetailsForm({ circle }: { circle: CircleDetail }) {
  const refresh = useRefreshCircles()
  const toast = useToast()
  const [name, setName] = useState(circle.name)
  const [description, setDescription] = useState(circle.description ?? '')
  const [icon, setIcon] = useState<string>(circle.icon)
  const [busy, setBusy] = useState(false)
  const [nameError, setNameError] = useState<string | null>(null)
  const [formError, setFormError] = useState<string | null>(null)
  const [stale, setStale] = useState(false)

  const unchanged = name.trim() === circle.name && description.trim() === (circle.description ?? '') && icon === circle.icon

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setFormError(null)
    if (name.trim() === '') {
      setNameError('Give the circle a name.')
      return
    }
    setBusy(true)
    try {
      await circlesApi.update(circle.id, { name, description, icon, version: circle.version })
      await refresh()
      toast.show('Saved')
    } catch (error) {
      if (error instanceof ApiError && error.code === 'CONFLICT_STALE_VERSION') setStale(true)
      else if (error instanceof ApiError && error.fieldMessage('name')) setNameError(error.fieldMessage('name')!)
      else setFormError(messageOf(error))
    } finally {
      setBusy(false)
    }
  }

  async function reload() {
    setStale(false)
    await refresh()
  }

  if (stale) {
    return (
      <ErrorState title="Someone else changed this circle while you were editing." onRetry={reload}>
        Load the latest version, then make your change again.
      </ErrorState>
    )
  }

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      {formError && (
        <p role="alert" className="rounded-control border border-owe/30 bg-owe-wash px-3.5 py-3 text-sm">
          {formError}
        </p>
      )}
      <TextField
        label="Name"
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
      <IconPicker value={icon} onChange={(next: CircleIcon) => setIcon(next)} />
      <div>
        <Button type="submit" loading={busy} disabled={unchanged} className="mt-2">
          Save changes
        </Button>
      </div>
    </form>
  )
}

export function CircleSettingsPage() {
  const id = Number(useParams().circleId)
  const circle = useCircle(id)
  const refresh = useRefreshCircles()
  const navigate = useNavigate()
  const toast = useToast()
  const [deleting, setDeleting] = useState(false)

  if (!Number.isInteger(id) || id <= 0) return <NotFoundContent />
  if (circle.isPending) {
    return (
      <div className="flex flex-col gap-6" aria-busy="true">
        <Skeleton className="h-10 w-1/2" />
        <Skeleton className="h-40 w-full" />
      </div>
    )
  }
  if (circle.isError) {
    if (circle.error instanceof ApiError && circle.error.status === 404) return <NotFoundContent />
    return (
      <ErrorState title="We couldn't load this circle." onRetry={() => circle.refetch()} retrying={circle.isFetching}>
        {messageOf(circle.error)}
      </ErrorState>
    )
  }

  const data = circle.data

  async function deleteCircle() {
    await circlesApi.remove(data.id, data.name)
    await refresh()
    toast.show(`${data.name} was deleted`)
    navigate('/circles')
  }

  return (
    <div className="flex flex-col gap-8">
      <header className="flex flex-col gap-4">
        <Link
          to={`/circles/${data.id}`}
          className="self-start rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4"
        >
          Back to {data.name}
        </Link>
        <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Circle settings</h1>
      </header>

      {data.yourRole !== 'ADMIN' ? (
        <p className="text-ink-soft">Only an admin of this circle can change its settings.</p>
      ) : (
        <>
          <Card className="px-5 py-5 sm:px-6">
            {/* Keyed on the version so the form picks up the latest values after a reload. */}
            <DetailsForm key={data.version} circle={data} />
          </Card>

          <section className="flex flex-col items-start gap-3 rounded-card border border-owe/30 px-5 py-5 sm:px-6">
            <h2 className="text-2xl leading-[30px]">Delete this circle</h2>
            <p className="max-w-prose text-ink-soft">
              The circle and everything in it disappears for all {data.memberCount} of its people. This can't be undone
              from the app.
            </p>
            <Button variant="destructive" onClick={() => setDeleting(true)}>
              Delete circle
            </Button>
          </section>

          <ConfirmDialog
            open={deleting}
            onOpenChange={setDeleting}
            title={`Delete ${data.name}?`}
            confirmLabel="Delete circle"
            destructive
            requireText={data.name}
            onConfirm={deleteCircle}
          >
            Everyone in the circle loses access to it straight away.
          </ConfirmDialog>
        </>
      )}
    </div>
  )
}
