import { ApiError } from '../../lib/api'

/** "Asha Rao" -> "AR", "Meera" -> "M". */
export function initials(name: string): string {
  const words = name.trim().split(/\s+/)
  return ((words[0]?.[0] ?? '') + (words.length > 1 ? (words[words.length - 1][0] ?? '') : '')).toUpperCase()
}

/** The message to show for a failed request: the server's own words when it sent some. */
export function messageOf(error: unknown): string {
  return error instanceof ApiError ? error.message : 'Something went wrong. Please try again.'
}
