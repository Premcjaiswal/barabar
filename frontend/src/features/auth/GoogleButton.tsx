import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { api } from '../../lib/api'

interface PublicConfig {
  googleClientId: string | null
}

interface GoogleIdentity {
  initialize: (options: { client_id: string; callback: (response: { credential?: string }) => void }) => void
  renderButton: (parent: HTMLElement, options: Record<string, string | number>) => void
}

declare global {
  interface Window {
    google?: { accounts?: { id?: GoogleIdentity } }
  }
}

const SCRIPT_SRC = 'https://accounts.google.com/gsi/client'

/** Loads Google's sign-in script once per page, however many buttons ask for it. */
let scriptPromise: Promise<void> | null = null
function loadGoogleScript(): Promise<void> {
  scriptPromise ??= new Promise<void>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = SCRIPT_SRC
    script.async = true
    script.onload = () => resolve()
    script.onerror = () => {
      scriptPromise = null
      reject(new Error('Google sign-in script failed to load'))
    }
    document.head.appendChild(script)
  })
  return scriptPromise
}

interface GoogleButtonProps {
  /** Receives the Google ID token to exchange with our server. */
  onCredential: (credential: string) => void
}

/**
 * "Continue with Google", shown only when the server has a Google client id configured.
 * Without one this renders nothing at all: no disabled button and no divider, and
 * Google's script is never requested.
 */
export function GoogleButton({ onCredential }: GoogleButtonProps) {
  const config = useQuery({
    queryKey: ['public-config'],
    queryFn: () => api.get<PublicConfig>('/config'),
    staleTime: Infinity,
  })
  const clientId = config.data?.googleClientId ?? null
  const slot = useRef<HTMLDivElement>(null)
  const handler = useRef(onCredential)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    handler.current = onCredential
  }, [onCredential])

  useEffect(() => {
    if (!clientId) return
    let cancelled = false
    loadGoogleScript()
      .then(() => {
        const google = window.google?.accounts?.id
        if (cancelled || !google || !slot.current) return
        google.initialize({
          client_id: clientId,
          callback: (response) => {
            if (response.credential) handler.current(response.credential)
          },
        })
        google.renderButton(slot.current, { theme: 'outline', size: 'large', text: 'continue_with', shape: 'pill', width: 320 })
      })
      .catch(() => {
        if (!cancelled) setFailed(true)
      })
    return () => {
      cancelled = true
    }
  }, [clientId])

  if (!clientId) return null

  return (
    <div className="flex flex-col gap-5" data-testid="google-sign-in">
      <div className="flex items-center gap-3 text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">
        <span className="h-px flex-1 bg-line" />
        or
        <span className="h-px flex-1 bg-line" />
      </div>
      {failed ? (
        <p className="text-sm text-ink-soft">Google sign-in couldn't load. Use your email and password instead.</p>
      ) : (
        <div ref={slot} className="flex min-h-11 justify-center" />
      )}
    </div>
  )
}
