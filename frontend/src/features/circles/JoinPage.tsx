import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { Button } from '../../components/Button'
import { Skeleton } from '../../components/primitives'
import { ApiError } from '../../lib/api'
import { useAuth } from '../auth/AuthProvider'
import { tokenFrom } from '../auth/formHelpers'
import { AuthLayout, FormError, TextLink } from '../auth/parts'
import { circlesApi, useRefreshCircles } from './api'
import { messageOf } from './helpers'

/**
 * Where an invite link lands. Anyone can see what they are invited to; joining needs an
 * account, and the invitation is carried through logging in or registering.
 */
export function JoinPage() {
  const location = useLocation()
  const navigate = useNavigate()
  const { status } = useAuth()
  const refresh = useRefreshCircles()
  // Read the token once, then clear it from the address bar so it does not sit in history.
  const [token] = useState(() => tokenFrom(location.hash))
  const [joining, setJoining] = useState(false)
  const [joinError, setJoinError] = useState<ApiError | Error | null>(null)

  useEffect(() => {
    if (location.hash) navigate({ pathname: location.pathname }, { replace: true })
  }, [location.hash, location.pathname, navigate])

  const preview = useQuery({
    queryKey: ['invitation-preview', token],
    queryFn: () => circlesApi.previewInvitation(token!),
    enabled: token !== null,
    retry: false,
    staleTime: Infinity,
  })

  async function join() {
    setJoining(true)
    setJoinError(null)
    try {
      const { circleId } = await circlesApi.acceptInvitation(token!)
      await refresh()
      navigate(`/circles/${circleId}`, { replace: true })
    } catch (error) {
      setJoinError(error instanceof Error ? error : new Error('failed'))
      setJoining(false)
    }
  }

  if (token === null || preview.isError || (joinError instanceof ApiError && joinError.code === 'INVITATION_UNUSABLE')) {
    const networkTrouble = preview.error instanceof ApiError && preview.error.isNetworkError
    return (
      <AuthLayout title="This invite link can't be used.">
        <FormError>
          {token === null
            ? 'The link is incomplete. Open it again from the message you were sent.'
            : networkTrouble
              ? messageOf(preview.error)
              : 'It has expired, was already used, or was cancelled.'}
        </FormError>
        <p className="text-sm text-ink-soft">Ask the person who invited you for a new link.</p>
        <p className="text-sm">
          <TextLink to="/">Go to the start</TextLink>
        </p>
      </AuthLayout>
    )
  }

  if (joinError instanceof ApiError && joinError.code === 'ALREADY_MEMBER') {
    return (
      <AuthLayout title="You're already in this circle.">
        <p className="text-sm">
          <TextLink to="/circles">Go to your circles</TextLink>
        </p>
      </AuthLayout>
    )
  }

  if (preview.isPending || status === 'loading') {
    return (
      <AuthLayout title="Opening your invitation…">
        <div role="status" aria-label="Loading">
          <Skeleton className="h-12 w-full" />
        </div>
      </AuthLayout>
    )
  }

  const { circleName, invitedName, invitedBy, memberCount } = preview.data
  const back = { from: `/join#t=${token}` }

  return (
    <AuthLayout
      title={`Join ${circleName}?`}
      lede={
        <>
          <strong className="text-ink">{invitedBy}</strong> invited you as{' '}
          <strong className="text-ink">{invitedName}</strong>. {memberCount} {memberCount === 1 ? 'person is' : 'people are'}{' '}
          in this circle.
        </>
      }
    >
      {joinError && <FormError>{messageOf(joinError)}</FormError>}
      {status === 'authenticated' ? (
        <Button onClick={join} loading={joining} fullWidth>
          Join circle
        </Button>
      ) : (
        <div className="flex flex-col gap-3">
          <p className="text-sm text-ink-soft">You need a Barabar account to join. Your invitation will be waiting.</p>
          <TextLink to="/register" state={back}>
            Create an account
          </TextLink>
          <TextLink to="/login" state={back}>
            Log in
          </TextLink>
        </div>
      )}
    </AuthLayout>
  )
}
