import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Button } from '../../components/Button'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { Skeleton } from '../../components/primitives'
import { ApiError } from '../../lib/api'
import { formatMoney } from '../../lib/money'
import { useUser } from '../auth/AuthProvider'
import { FormError, PasswordField } from '../auth/parts'
import { messageOf } from '../circles/helpers'
import { accountApi, useDeletionPreview } from './api'
import type { DeletionPreview } from './api'

const CONFIRM_WORD = 'DELETE'

/** What deleting the account will do, in the person's own circles, before they confirm. */
function Consequences({ preview }: { preview: DeletionPreview }) {
  const heading = 'text-sm font-semibold text-ink'
  const list = 'mt-1.5 list-disc space-y-1 pl-5 text-sm text-ink'
  return (
    <div className="flex flex-col gap-4">
      {preview.outstanding.length > 0 && (
        <section aria-labelledby="delete-outstanding">
          <h3 id="delete-outstanding" className={heading}>
            You are not settled up
          </h3>
          <ul className={list}>
            {preview.outstanding.map((row) => (
              <li key={row.circleId}>
                {row.circleName}:{' '}
                {row.yourNetMinor > 0
                  ? `you are owed ${formatMoney(row.yourNetMinor)}`
                  : `you owe ${formatMoney(-row.yourNetMinor)}`}
              </li>
            ))}
          </ul>
          <p className="mt-1.5 text-sm text-ink-soft">
            You can still delete your account. These amounts stay in the circle against "Deleted user", and you will
            not be able to sign in to settle them.
          </p>
        </section>
      )}
      {preview.circlesToBeDeleted.length > 0 && (
        <section aria-labelledby="delete-circles">
          <h3 id="delete-circles" className={heading}>
            {preview.circlesToBeDeleted.length === 1 ? 'This circle will be deleted' : 'These circles will be deleted'}
          </h3>
          <ul className={list}>
            {preview.circlesToBeDeleted.map((circle) => (
              <li key={circle.id}>{circle.name}</li>
            ))}
          </ul>
          <p className="mt-1.5 text-sm text-ink-soft">
            {preview.circlesToBeDeleted.length === 1
              ? 'Nobody else in it has an account, so nobody could open it.'
              : 'Nobody else in them has an account, so nobody could open them.'}
          </p>
        </section>
      )}
      {preview.adminTransfers.length > 0 && (
        <section aria-labelledby="delete-admins">
          <h3 id="delete-admins" className={heading}>
            Someone else becomes the admin
          </h3>
          <ul className={list}>
            {preview.adminTransfers.map((transfer) => (
              <li key={transfer.circleId}>
                {transfer.circleName}: {transfer.newAdminName}
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}

/**
 * Confirms deleting the account. It shows what will happen first, then asks for the word
 * DELETE and, where the account has one, the password. Render it only while open.
 */
export function DeleteAccountDialog({ onClose }: { onClose: () => void }) {
  const user = useUser()
  const navigate = useNavigate()
  const preview = useDeletionPreview(true)
  const [typed, setTyped] = useState('')
  const [password, setPassword] = useState('')
  const [passwordError, setPasswordError] = useState<string | null>(null)
  const [formError, setFormError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const ready = preview.isSuccess && typed === CONFIRM_WORD && (!user.hasPassword || password !== '')

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (!ready || busy) return
    setBusy(true)
    setFormError(null)
    setPasswordError(null)
    try {
      await accountApi.remove({ confirm: typed, ...(user.hasPassword ? { password } : {}) })
    } catch (error) {
      if (error instanceof ApiError && (error.code === 'INVALID_CREDENTIALS' || error.fieldMessage('password'))) {
        setPasswordError(error.fieldMessage('password') ?? error.message)
      } else {
        setFormError(messageOf(error))
      }
      setBusy(false)
      return
    }
    // The server has ended every session. The goodbye page forgets it here once it is on
    // screen; forgetting it now would make the guard on this page send us to log in instead.
    await navigate('/goodbye', { replace: true, state: { deleted: true } })
  }

  return (
    <Dialog
      open
      onOpenChange={(open) => !open && !busy && onClose()}
      title="Delete your account?"
      description="This closes your account for good. It cannot be undone."
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={busy}>
            Keep my account
          </Button>
          <Button type="submit" form="delete-account" variant="destructive" loading={busy} disabled={!ready}>
            Delete account
          </Button>
        </>
      }
    >
      <form id="delete-account" onSubmit={submit} noValidate className="flex flex-col gap-5">
        {formError && <FormError>{formError}</FormError>}

        {preview.isPending ? (
          <div className="flex flex-col gap-3" aria-busy="true">
            <Skeleton className="h-5 w-2/3" />
            <Skeleton className="h-5 w-1/2" />
          </div>
        ) : preview.isError ? (
          <div className="flex flex-col items-start gap-3">
            <p role="alert" className="text-sm">
              We couldn't check what deleting your account would affect, so it can't be deleted right now.{' '}
              {messageOf(preview.error)}
            </p>
            <Button variant="secondary" onClick={() => preview.refetch()} loading={preview.isFetching}>
              Try again
            </Button>
          </div>
        ) : (
          <>
            <Consequences preview={preview.data} />
            <p className="text-sm text-ink">
              Your name, email address, phone number and password are erased. Expenses and payments you were part of
              stay in your circles under the name "Deleted user", so that nobody else's balance changes.
            </p>
            <TextField
              label={`Type ${CONFIRM_WORD} to confirm`}
              value={typed}
              onChange={(e) => setTyped(e.target.value)}
              autoComplete="off"
              autoCapitalize="characters"
              spellCheck={false}
            />
            {user.hasPassword && (
              <PasswordField
                label="Your password"
                autoComplete="current-password"
                value={password}
                onChange={(e) => {
                  setPassword(e.target.value)
                  setPasswordError(null)
                }}
                error={passwordError ?? undefined}
              />
            )}
          </>
        )}
      </form>
    </Dialog>
  )
}
