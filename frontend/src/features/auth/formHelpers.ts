import type { FieldValues, Path, UseFormSetError } from 'react-hook-form'
import { z } from 'zod'
import { ApiError } from '../../lib/api'

/** Mirrors the server rules (docs/API_SPECIFICATION.md section 2). The server remains the authority. */
export const passwordRule = z
  .string()
  .min(10, 'Use at least 10 characters.')
  .refine((value) => new TextEncoder().encode(value).length <= 72, 'Use a shorter password (72 characters at most).')

/**
 * Puts a failed request's errors where the user will see them: field messages under
 * their inputs, and anything else returned as text for the form-level banner.
 */
export function applyServerError<T extends FieldValues>(
  error: unknown,
  setError: UseFormSetError<T>,
  fields: ReadonlyArray<Path<T>>,
): string | null {
  if (!(error instanceof ApiError)) return 'Something went wrong. Please try again.'
  let placed = false
  for (const fieldError of error.fieldErrors) {
    const field = fields.find((f) => f === fieldError.field)
    if (field) {
      setError(field, { message: fieldError.message })
      placed = true
    }
  }
  return placed ? null : error.message
}

/** Extracts the single-use token from a URL fragment such as "#t=abc". */
export function tokenFrom(hash: string): string | null {
  return /^#t=([A-Za-z0-9_-]+)$/.exec(hash)?.[1] ?? null
}

/** Reads a single-use token from the address bar's fragment and removes it from there. */
export function takeTokenFromHash(): string | null {
  const token = tokenFrom(window.location.hash)
  if (!token) return null
  window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
  return token
}
