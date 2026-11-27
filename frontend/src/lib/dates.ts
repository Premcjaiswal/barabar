const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

/**
 * Formats a date the way the app shows dates everywhere: "25 Nov 2026".
 * Accepts an ISO timestamp (shown in the viewer's own time zone) or a plain YYYY-MM-DD date.
 */
export function formatDate(value: string): string {
  const plain = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value)
  if (plain) {
    return `${Number(plain[3])} ${MONTHS[Number(plain[2]) - 1]} ${plain[1]}`
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return `${date.getDate()} ${MONTHS[date.getMonth()]} ${date.getFullYear()}`
}

function pad(n: number): string {
  return n.toString().padStart(2, '0')
}

/** Today's calendar date where the viewer is, as YYYY-MM-DD. */
export function todayIso(now: Date = new Date()): string {
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

/** A day heading for lists: "Today", "Yesterday", or the date. Takes a YYYY-MM-DD date. */
export function formatDay(isoDate: string, now: Date = new Date()): string {
  if (isoDate === todayIso(now)) return 'Today'
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1)
  if (isoDate === todayIso(yesterday)) return 'Yesterday'
  return formatDate(isoDate)
}

/**
 * When something happened, for a timeline already grouped by day: "just now", "12 min ago",
 * "3 h ago" for today, and the time of day ("14:05") for anything older than six hours.
 */
export function formatWhen(iso: string, now: Date = new Date()): string {
  const then = new Date(iso)
  if (Number.isNaN(then.getTime())) return ''
  const minutes = Math.floor((now.getTime() - then.getTime()) / 60_000)
  if (minutes < 1) return 'just now'
  if (minutes < 60) return `${minutes} min ago`
  if (minutes < 360) return `${Math.floor(minutes / 60)} h ago`
  return `${pad(then.getHours())}:${pad(then.getMinutes())}`
}
