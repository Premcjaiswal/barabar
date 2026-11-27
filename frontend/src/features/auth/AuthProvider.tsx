import { useQueryClient } from '@tanstack/react-query'
import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { api, registerSession } from '../../lib/api'
import { endSession, getAccessToken, refreshSession, setAccessToken } from './session'
import type { SignInResponse, User } from './session'

type AuthState =
  | { status: 'loading'; user: null }
  | { status: 'anonymous'; user: null }
  | { status: 'authenticated'; user: User }

interface AuthApi {
  status: AuthState['status']
  user: User | null
  /** Call with the response of a successful register, login or Google sign-in. */
  signIn: (response: SignInResponse) => void
  signOut: () => Promise<void>
  /** Re-reads the profile, for example after the email was verified in another tab. */
  reloadUser: () => Promise<void>
  /** Takes a profile the server has just returned, after the user edited it. */
  userChanged: (user: User) => void
  /** Forgets the session without telling the server, for when the server has already ended it (the account was deleted). */
  sessionEnded: () => void
}

const AuthContext = createContext<AuthApi | null>(null)

/**
 * Owns "who is signed in". On start it tries to restore the session from the refresh
 * cookie; until that answers, the status is 'loading' and guarded pages show nothing.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({ status: 'loading', user: null })
  const queryClient = useQueryClient()

  const becomeAnonymous = useCallback(() => {
    setAccessToken(null)
    // Nothing fetched for one person may be shown to the next.
    queryClient.clear()
    setState({ status: 'anonymous', user: null })
  }, [queryClient])

  useEffect(() => {
    registerSession({
      getAccessToken,
      refresh: async () => (await refreshSession()) !== null,
      onSessionLost: becomeAnonymous,
    })
    let cancelled = false
    void refreshSession().then((session) => {
      if (cancelled) return
      setState(session ? { status: 'authenticated', user: session.user } : { status: 'anonymous', user: null })
    })
    return () => {
      cancelled = true
      registerSession(null)
    }
  }, [becomeAnonymous])

  const signIn = useCallback(
    (response: SignInResponse) => {
      setAccessToken(response.accessToken)
      queryClient.clear()
      setState({ status: 'authenticated', user: response.user })
    },
    [queryClient],
  )

  const signOut = useCallback(async () => {
    await endSession()
    becomeAnonymous()
  }, [becomeAnonymous])

  const reloadUser = useCallback(async () => {
    const user = await api.get<User>('/me')
    setState({ status: 'authenticated', user })
  }, [])

  const userChanged = useCallback((user: User) => {
    setState({ status: 'authenticated', user })
  }, [])

  const value = useMemo<AuthApi>(
    () => ({
      status: state.status,
      user: state.user,
      signIn,
      signOut,
      reloadUser,
      userChanged,
      sessionEnded: becomeAnonymous,
    }),
    [state, signIn, signOut, reloadUser, userChanged, becomeAnonymous],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

// eslint-disable-next-line react/only-export-components
export function useAuth(): AuthApi {
  const auth = useContext(AuthContext)
  if (!auth) throw new Error('useAuth must be used inside <AuthProvider>')
  return auth
}

/** The signed-in user. Only for components rendered inside RequireAuth. */
// eslint-disable-next-line react/only-export-components
export function useUser(): User {
  const { user } = useAuth()
  if (!user) throw new Error('useUser must be used on a page that requires sign-in')
  return user
}
