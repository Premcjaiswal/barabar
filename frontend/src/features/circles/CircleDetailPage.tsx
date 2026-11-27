import { ChevronRight, Settings, UserPlus } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { NotFoundContent } from '../../app/SystemPages'
import { Button } from '../../components/Button'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { Card, ErrorState, Seal, Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { ApiError } from '../../lib/api'
import { BalanceSection } from '../balances/BalanceSection'
import { ExpenseSection } from '../expenses/ExpenseSection'
import { useRecurring } from '../recurring/api'
import { circlesApi, useCircle, useRefreshCircles } from './api'
import type { CircleDetail, CreatedInvitation, Member } from './api'
import { initials, messageOf } from './helpers'
import { Chip, CircleSeal, ConfirmDialog, InviteLink } from './parts'

/** Adds someone by name, then shows the invite link that lets the real person claim the spot. */
function AddPersonDialog({ circle, open, onOpenChange }: { circle: CircleDetail; open: boolean; onOpenChange: (o: boolean) => void }) {
  const refresh = useRefreshCircles()
  const [name, setName] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [added, setAdded] = useState<{ name: string; invitation: CreatedInvitation | null } | null>(null)

  function close(next: boolean) {
    if (!next) {
      setName('')
      setError(null)
      setAdded(null)
    }
    onOpenChange(next)
  }

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (name.trim() === '') {
      setError('Enter their name.')
      return
    }
    setBusy(true)
    setError(null)
    try {
      const member = await circlesApi.addMember(circle.id, name)
      // The person is in the circle now. The link is a second step; if it fails they can
      // still be invited from their row.
      const invitation = await circlesApi.createInvitation(circle.id, member.id).catch(() => null)
      await refresh()
      setAdded({ name: member.displayName, invitation })
    } catch (e) {
      setError(e instanceof ApiError ? (e.fieldMessage('displayName') ?? e.message) : messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  if (added) {
    return (
      <Dialog
        open={open}
        onOpenChange={close}
        title={`${added.name} is in the circle`}
        description="You can include them in expenses straight away."
        footer={<Button onClick={() => close(false)}>Done</Button>}
      >
        {added.invitation ? (
          <InviteLink invitation={added.invitation} name={added.name} />
        ) : (
          <p className="text-ink">
            We couldn't make an invite link just now. Open {added.name} in the list to try again.
          </p>
        )}
      </Dialog>
    )
  }

  return (
    <Dialog
      open={open}
      onOpenChange={close}
      title="Add a person"
      description="Add them by name now. They can join later with an invite link."
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <TextField
          label="Their name"
          placeholder="Rohit"
          maxLength={80}
          value={name}
          onChange={(e) => {
            setName(e.target.value)
            setError(null)
          }}
          error={error ?? undefined}
          autoComplete="off"
        />
        <Button type="submit" loading={busy} fullWidth>
          Add to circle
        </Button>
      </form>
    </Dialog>
  )
}

/** Everything that can be done to one member: rename, role, invite link, remove or leave. */
function MemberDialog({ circle, member, onClose }: { circle: CircleDetail; member: Member; onClose: () => void }) {
  const refresh = useRefreshCircles()
  const toast = useToast()
  const navigate = useNavigate()
  const isAdmin = circle.yourRole === 'ADMIN'
  const canRename = isAdmin || member.isYou
  const [name, setName] = useState(member.displayName)
  const [nameError, setNameError] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState<string | null>(null)
  const [invitation, setInvitation] = useState<CreatedInvitation | null>(null)
  const [confirming, setConfirming] = useState(false)

  async function run(key: string, action: () => Promise<unknown>, done?: string) {
    setBusy(key)
    setError(null)
    try {
      await action()
      await refresh()
      if (done) toast.show(done)
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setBusy(null)
    }
  }

  async function rename(event: React.FormEvent) {
    event.preventDefault()
    if (name.trim() === '') {
      setNameError('Enter a name.')
      return
    }
    setBusy('rename')
    setNameError(null)
    try {
      await circlesApi.updateMember(circle.id, member.id, { displayName: name })
      await refresh()
      toast.show('Name changed')
    } catch (e) {
      setNameError(e instanceof ApiError ? (e.fieldMessage('displayName') ?? e.message) : messageOf(e))
    } finally {
      setBusy(null)
    }
  }

  async function removeOrLeave() {
    await circlesApi.removeMember(circle.id, member.id)
    await refresh()
    if (member.isYou) {
      toast.show(`You left ${circle.name}`)
      navigate('/circles')
    } else {
      toast.show(`${member.displayName} was removed`)
      onClose()
    }
  }

  return (
    <>
      <Dialog
        open={!confirming}
        onOpenChange={(open) => !open && onClose()}
        title={member.displayName}
        description={
          member.accountDeleted
            ? 'Deleted their account'
            : member.hasAccount
              ? member.role === 'ADMIN'
                ? 'Admin of this circle'
                : 'Member of this circle'
              : 'Not joined yet'
        }
      >
        <div className="flex flex-col gap-6">
          {error && (
            <p role="alert" className="rounded-control border border-owe/30 bg-owe-wash px-3.5 py-3 text-sm">
              {error}
            </p>
          )}

          {canRename && (
            <form onSubmit={rename} noValidate className="flex items-end gap-2">
              <TextField
                label={member.isYou ? 'Your name in this circle' : 'Name in this circle'}
                maxLength={80}
                value={name}
                onChange={(e) => {
                  setName(e.target.value)
                  setNameError(null)
                }}
                error={nameError ?? undefined}
                className="flex-1"
              />
              <Button
                type="submit"
                variant="secondary"
                loading={busy === 'rename'}
                disabled={name.trim() === member.displayName}
                className={nameError ? 'mb-7' : undefined}
              >
                Save
              </Button>
            </form>
          )}

          {member.accountDeleted && (
            <p className="text-sm text-ink-soft">
              This person deleted their Barabar account. Their expenses and payments stay, so nobody's balance changed.
              {member.status === 'ACTIVE' && ' Once they are settled up, an admin can remove them from the circle.'}
            </p>
          )}

          {!member.hasAccount && !member.accountDeleted && (
            <section className="flex flex-col gap-3">
              <h3 className="text-sm font-semibold text-ink">Invite link</h3>
              {invitation ? (
                <InviteLink invitation={invitation} name={member.displayName} />
              ) : (
                <>
                  <p className="text-sm text-ink-soft">
                    {member.invitePending
                      ? `${member.displayName} has a link that hasn't been used yet. Making a new one cancels it.`
                      : `Make a link so ${member.displayName} can join and see this circle.`}
                  </p>
                  <div className="flex flex-wrap gap-2">
                    <Button
                      variant="secondary"
                      loading={busy === 'invite'}
                      onClick={() =>
                        run('invite', async () => setInvitation(await circlesApi.createInvitation(circle.id, member.id)))
                      }
                    >
                      {member.invitePending ? 'Make a new link' : 'Make invite link'}
                    </Button>
                    {member.invitePending && (
                      <Button
                        variant="quiet"
                        loading={busy === 'revoke'}
                        onClick={() => run('revoke', () => circlesApi.revokeInvitation(circle.id, member.id), 'Link cancelled')}
                      >
                        Cancel link
                      </Button>
                    )}
                  </div>
                </>
              )}
            </section>
          )}

          {isAdmin && member.hasAccount && !member.isYou && (
            <section className="flex flex-col items-start gap-2">
              <h3 className="text-sm font-semibold text-ink">Role</h3>
              <p className="text-sm text-ink-soft">
                Admins can rename and remove people, change the circle's details and delete the circle.
              </p>
              <Button
                variant="secondary"
                loading={busy === 'role'}
                onClick={() =>
                  run(
                    'role',
                    () =>
                      circlesApi.updateMember(circle.id, member.id, { role: member.role === 'ADMIN' ? 'MEMBER' : 'ADMIN' }),
                    member.role === 'ADMIN' ? `${member.displayName} is no longer an admin` : `${member.displayName} is now an admin`,
                  )
                }
              >
                {member.role === 'ADMIN' ? 'Remove admin role' : 'Make admin'}
              </Button>
            </section>
          )}

          {(member.isYou || isAdmin) && (
            <section className="flex flex-col items-start gap-2 border-t border-line pt-5">
              <Button variant="destructive" onClick={() => setConfirming(true)}>
                {member.isYou ? 'Leave circle' : 'Remove from circle'}
              </Button>
            </section>
          )}
        </div>
      </Dialog>

      <ConfirmDialog
        open={confirming}
        onOpenChange={setConfirming}
        title={member.isYou ? `Leave ${circle.name}?` : `Remove ${member.displayName}?`}
        confirmLabel={member.isYou ? 'Leave circle' : 'Remove'}
        destructive
        onConfirm={removeOrLeave}
      >
        {member.isYou
          ? "You won't see this circle any more. You can come back if someone sends you a new invite link."
          : `${member.displayName} will no longer be part of this circle.`}
      </ConfirmDialog>
    </>
  )
}

function MemberRow({ circle, member, onOpen }: { circle: CircleDetail; member: Member; onOpen: () => void }) {
  // A plain member can act on themself and on people who have not joined (to invite them).
  const placeholder = !member.hasAccount && !member.accountDeleted
  const actionable = circle.yourRole === 'ADMIN' || member.isYou || placeholder
  const content = (
    <>
      <Seal tone="sand" pending={placeholder}>
        {initials(member.displayName)}
      </Seal>
      <div className="min-w-0 flex-1 text-left">
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
          <span className="truncate text-base text-ink">{member.displayName}</span>
          {member.isYou && <Chip>You</Chip>}
          {member.role === 'ADMIN' && <Chip tone="accent">Admin</Chip>}
        </div>
        {placeholder && (
          <div className="text-sm text-ink-soft">{member.invitePending ? 'Not joined yet · invite link sent' : 'Not joined yet'}</div>
        )}
        {member.accountDeleted && <div className="text-sm text-ink-soft">Account deleted</div>}
      </div>
    </>
  )

  if (!actionable) {
    return <li className="flex items-center gap-3 px-5 py-3 sm:px-6">{content}</li>
  }
  return (
    <li>
      <button
        type="button"
        onClick={onOpen}
        className="flex w-full items-center gap-3 px-5 py-3 transition-colors duration-150 hover:bg-sunken/60 sm:px-6"
      >
        {/* Spoken before the name, so the button says what it does and still contains its visible text. */}
        <span className="sr-only">Manage </span>
        {content}
        <ChevronRight aria-hidden="true" className="size-5 shrink-0 text-ink-soft" strokeWidth={1.5} />
      </button>
    </li>
  )
}

export function CircleDetailPage() {
  const id = Number(useParams().circleId)
  const circle = useCircle(id)
  // Only to notice a repeating expense that has stopped. If this fails to load, the page simply shows no notice.
  const recurring = useRecurring(id)
  const [adding, setAdding] = useState(false)
  const [openMemberId, setOpenMemberId] = useState<number | null>(null)

  if (!Number.isInteger(id) || id <= 0) return <NotFoundContent />
  if (circle.isPending) {
    return (
      <div className="flex flex-col gap-6" aria-busy="true">
        <Skeleton className="h-10 w-1/2" />
        <Skeleton className="h-5 w-1/3" />
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6">
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
        </Card>
      </div>
    )
  }
  if (circle.isError) {
    // 404 covers both "no such circle" and "not yours": the page says the same for either.
    if (circle.error instanceof ApiError && circle.error.status === 404) return <NotFoundContent />
    return (
      <ErrorState title="We couldn't load this circle." onRetry={() => circle.refetch()} retrying={circle.isFetching}>
        {messageOf(circle.error)}
      </ErrorState>
    )
  }

  const data = circle.data
  const people = data.members.filter((m) => m.status === 'ACTIVE')
  const openMember = people.find((m) => m.id === openMemberId)
  const onlyYou = people.length === 1
  const needsAttention = (recurring.data ?? []).filter((t) => t.needsAttention)

  const peopleSection = (
    <section className="flex flex-col gap-4" aria-labelledby="people-heading">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="people-heading" className="text-2xl leading-[30px]">
          {onlyYou ? "It's just you so far" : `${people.length} people`}
        </h2>
        <Button
          variant={onlyYou ? 'primary' : 'secondary'}
          onClick={() => setAdding(true)}
          icon={<UserPlus aria-hidden="true" className="size-4" strokeWidth={1.5} />}
        >
          Add a person
        </Button>
      </div>
      {onlyYou && (
        <p className="max-w-prose text-ink-soft">
          Add the people you share costs with. They don't need an account yet; add them by name and send an invite
          link whenever you like.
        </p>
      )}
      <Card className="overflow-hidden">
        <ul className="divide-y divide-line">
          {people.map((member) => (
            <MemberRow key={member.id} circle={data} member={member} onOpen={() => setOpenMemberId(member.id)} />
          ))}
        </ul>
      </Card>
    </section>
  )

  return (
    <div className="flex flex-col gap-8">
      <header className="flex flex-col gap-4">
        <Link to="/circles" className="self-start rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4">
          All circles
        </Link>
        <div className="flex items-start gap-4">
          <CircleSeal icon={data.icon} id={data.id} />
          <div className="min-w-0 flex-1">
            <h1 className="break-words text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">{data.name}</h1>
            {data.description && <p className="mt-1 text-ink-soft">{data.description}</p>}
            <p className="mt-2 flex flex-wrap gap-x-5 gap-y-1">
              <Link
                to={`/activity?circle=${data.id}`}
                className="rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4"
              >
                Activity in this circle
              </Link>
              <Link
                to={`/circles/${data.id}/recurring`}
                className="rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4"
              >
                Repeating expenses
              </Link>
            </p>
          </div>
          {data.yourRole === 'ADMIN' && (
            <Link
              to={`/circles/${data.id}/settings`}
              aria-label="Circle settings"
              className="inline-flex size-11 shrink-0 items-center justify-center rounded-full text-ink-soft transition-colors duration-150 hover:bg-sunken hover:text-ink"
            >
              <Settings aria-hidden="true" className="size-5" strokeWidth={1.5} />
            </Link>
          )}
        </div>
      </header>

      {needsAttention.length > 0 && (
        <p role="status" className="rounded-card border border-owe/30 bg-owe-wash px-5 py-4 text-ink">
          <span className="font-semibold">
            {needsAttention.length === 1
              ? `The repeating expense "${needsAttention[0].description}" has stopped.`
              : `${needsAttention.length} repeating expenses have stopped.`}
          </span>{' '}
          Someone in {needsAttention.length === 1 ? 'it' : 'them'} has left the circle.{' '}
          <Link to={`/circles/${data.id}/recurring`} className="rounded-sm font-semibold text-accent-ink underline underline-offset-4">
            Review repeating expenses
          </Link>
        </p>
      )}

      {onlyYou ? (
        // With nobody else in the circle there is no one to split with yet, so people come first.
        peopleSection
      ) : (
        // Narrower screens read top to bottom: balances, expenses, people. From 1280px the
        // balances get a column of their own beside the ledger (AppShell widens the page to fit).
        <div className="flex flex-col gap-8 xl:grid xl:grid-cols-[minmax(0,1fr)_300px] xl:items-start">
          <div className="xl:col-start-2 xl:row-start-1">
            <BalanceSection circle={data} />
          </div>
          <div className="flex min-w-0 flex-col gap-8 xl:col-start-1 xl:row-start-1">
            <ExpenseSection circle={data} />
            {peopleSection}
          </div>
        </div>
      )}

      <AddPersonDialog circle={data} open={adding} onOpenChange={setAdding} />
      {openMember && (
        // Keyed so each member gets a fresh dialog (name field, any link shown) of their own.
        <MemberDialog key={openMember.id} circle={data} member={openMember} onClose={() => setOpenMemberId(null)} />
      )}
    </div>
  )
}
