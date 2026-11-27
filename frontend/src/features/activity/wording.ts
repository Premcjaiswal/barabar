import { formatMoney } from '../../lib/money'
import type { Activity } from './api'

function text(value: unknown, fallback: string): string {
  return typeof value === 'string' && value !== '' ? value : fallback
}

function money(value: unknown): string {
  return typeof value === 'number' ? `, ${formatMoney(value)}` : ''
}

/**
 * One timeline entry as a sentence: "Asha added Dinner, ₹4,800.00". The names and amounts
 * come from the snapshot saved when it happened, so the sentence stays true after a rename
 * or an edit. `withCircle` adds ", in Goa 2026" for a timeline that mixes circles.
 */
export function describeActivity(activity: Activity, withCircle: boolean): string {
  const who = activity.actor === null ? 'Barabar' : activity.actor.isYou ? 'You' : activity.actor.displayName
  const d = activity.details
  const where = withCircle ? `, in ${activity.circleName}` : ''
  const payment = `${text(d.from, 'someone')} paid ${text(d.to, 'someone')}${money(d.amountMinor)}`

  const repeating = `${text(d.description, 'an expense')}${money(d.amountMinor)}`
  const how = d.frequency === 'WEEKLY' ? 'every week' : 'every month'

  switch (activity.type) {
    case 'CIRCLE_CREATED':
      return `${who} started the circle ${text(d.name, activity.circleName)}`
    case 'CIRCLE_UPDATED':
      return `${who} changed the circle's settings${where}`
    case 'MEMBER_ADDED':
      return `${who} added ${text(d.name, 'someone')}${where}`
    case 'MEMBER_JOINED':
      return `${who} joined${withCircle ? ` ${activity.circleName}` : ' the circle'}`
    case 'MEMBER_RENAMED':
      return `${who} renamed ${text(d.from, 'someone')} to ${text(d.to, 'a new name')}${where}`
    case 'MEMBER_ROLE_CHANGED':
      return d.role === 'ADMIN'
        ? `${who} made ${text(d.name, 'someone')} an admin${where}`
        : `${who} removed ${text(d.name, 'someone')}'s admin role${where}`
    case 'MEMBER_LEFT':
      return `${who} left${withCircle ? ` ${activity.circleName}` : ' the circle'}`
    case 'ACCOUNT_DELETED':
      return d.settled === true
        ? `Someone deleted their Barabar account and left${withCircle ? ` ${activity.circleName}` : ' the circle'}`
        : `Someone deleted their Barabar account${where}. They stay as "Deleted user" until they are settled up`
    case 'MEMBER_REMOVED':
      return `${who} removed ${text(d.name, 'someone')}${where}`
    case 'EXPENSE_ADDED':
      return d.repeating === true
        ? `${text(d.description, 'A repeating expense')}${money(d.amountMinor)} was added because it repeats${where}`
        : `${who} added ${text(d.description, 'an expense')}${money(d.amountMinor)}${where}`
    case 'EXPENSE_UPDATED':
      return `${who} changed ${text(d.description, 'an expense')}${money(d.amountMinor)}${where}`
    case 'EXPENSE_DELETED':
      return `${who} deleted ${text(d.description, 'an expense')}${money(d.amountMinor)}${where}`
    case 'EXPENSE_RESTORED':
      return `${who} restored ${text(d.description, 'an expense')}${money(d.amountMinor)}${where}`
    case 'SETTLEMENT_RECORDED':
      return `${who} recorded that ${payment}${where}`
    case 'SETTLEMENT_DELETED':
      return `${who} deleted the record that ${payment}${where}`
    case 'SETTLEMENT_RESTORED':
      return `${who} restored the record that ${payment}${where}`
    case 'RECURRING_CREATED':
      return `${who} set ${repeating} to repeat ${how}${where}`
    case 'RECURRING_UPDATED':
      return `${who} changed the repeating expense ${repeating}${where}`
    case 'RECURRING_PAUSED':
      return `${who} paused the repeating expense ${repeating}${where}`
    case 'RECURRING_RESUMED':
      return `${who} resumed the repeating expense ${repeating}${where}`
    case 'RECURRING_DELETED':
      return `${who} deleted the repeating expense ${repeating}${where}`
    case 'RECURRING_ENDED':
      return `The repeating expense ${repeating} reached its end date${where}`
    case 'RECURRING_NEEDS_ATTENTION':
      return `The repeating expense ${repeating} was paused because someone in it has left${where}`
    default:
      return `${who} made a change${where}`
  }
}
