import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { ChoiceChips } from '../../components/ChoiceChips'
import { TextField } from '../../components/Field'
import { Amount, Card, EmptyState, ErrorState, LedgerRow, Skeleton } from '../../components/primitives'
import { formatDate, todayIso } from '../../lib/dates'
import { formatMoney } from '../../lib/money'
import { useCircles } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { CATEGORY_LABELS } from '../expenses/api'
import { presetRange, RANGE_OPTIONS, rangeProblem, useInsights } from './api'
import type { Insights, RangeChoice } from './api'

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
const LONG_MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']

/** 0 stands for "all circles" in the filter, since a circle's id is never 0. */
const ALL = 0

function monthName(month: string, long = false): string {
  const index = Number(month.slice(5, 7)) - 1
  return `${(long ? LONG_MONTHS : MONTHS)[index]} ${month.slice(0, 4)}`
}

/** Basis points as a percentage with one decimal: 5545 becomes "55.5%". */
function percent(basisPoints: number): string {
  return `${(basisPoints / 100).toFixed(1)}%`
}

/** Whole rupees, for labels on a chart where paise would only crowd it. */
function wholeRupees(minor: number): string {
  return `₹${Math.round(minor / 100).toLocaleString('en-IN')}`
}

const sectionTitle = 'text-2xl leading-[30px]'

function ByCategory({ data }: { data: Insights }) {
  return (
    <section className="flex flex-col gap-4" aria-labelledby="by-category">
      <h2 id="by-category" className={sectionTitle}>
        By category
      </h2>
      <Card className="px-5 py-2 sm:px-6">
        <ul className="divide-y divide-line">
          {data.byCategory.map((row) => (
            <li key={row.category} className="py-3">
              <div className="flex items-baseline justify-between gap-3">
                <span className="text-ink">{CATEGORY_LABELS[row.category]}</span>
                <span className="shrink-0 text-right">
                  <Amount minor={row.shareMinor} className="font-semibold" />{' '}
                  <span className="tabular inline-block w-14 text-sm text-ink-soft">{percent(row.basisPoints)}</span>
                </span>
              </div>
              {/* The bar repeats the percentage beside it, so it is hidden from screen readers. */}
              <div aria-hidden="true" className="mt-2 h-1.5 rounded-full bg-sunken">
                <div className="h-full rounded-full bg-accent" style={{ width: `${row.basisPoints / 100}%` }} />
              </div>
            </li>
          ))}
        </ul>
      </Card>
    </section>
  )
}

/** Bars for each month. Every bar can be focused and names its month and amount; the same figures follow as a table. */
function ByMonth({ data }: { data: Insights }) {
  const months = data.byMonth
  const highest = Math.max(...months.map((m) => m.shareMinor), 1)
  // Drawn at the real width of its container, one unit to a pixel, so the labels stay the
  // same readable size on a phone as on a desktop instead of shrinking with the drawing.
  const frame = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(640)
  useEffect(() => {
    const element = frame.current
    if (!element || typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(([entry]) => setWidth(Math.max(Math.round(entry.contentRect.width), 240)))
    observer.observe(element)
    return () => observer.disconnect()
  }, [])
  const height = 200
  const top = 24
  const bottom = 26
  const slot = width / months.length
  const barWidth = Math.min(slot * 0.6, 56)
  // With many months the labels would run into each other: show amounts for up to 8, and every nth month name.
  // How many labels fit depends on the room each month gets.
  const showAmounts = slot >= 56
  const labelEvery = Math.max(1, Math.ceil(40 / slot))

  return (
    <section className="flex flex-col gap-4" aria-labelledby="by-month">
      <h2 id="by-month" className={sectionTitle}>
        By month
      </h2>
      <Card className="px-5 py-5 sm:px-6">
        <div ref={frame}>
        <svg viewBox={`0 0 ${width} ${height}`} width={width} height={height} role="group" aria-label="Your share for each month" className="block max-w-full">
          <line x1="0" x2={width} y1={height - bottom} y2={height - bottom} stroke="var(--color-line)" />
          {months.map((month, index) => {
            const barHeight = Math.round(((height - top - bottom) * month.shareMinor) / highest)
            const x = slot * index + (slot - barWidth) / 2
            const y = height - bottom - barHeight
            return (
              <g
                key={month.month}
                tabIndex={0}
                role="img"
                aria-label={`${monthName(month.month, true)}: ${formatMoney(month.shareMinor)}`}
                className="outline-none [&:focus-visible>rect]:stroke-ink [&:focus-visible>rect]:[stroke-width:2]"
              >
                <title>{`${monthName(month.month, true)}: ${formatMoney(month.shareMinor)}`}</title>
                {/* A full-height, invisible target so months with nothing can still be pointed at and focused. */}
                <rect x={slot * index} y={top} width={slot} height={height - top - bottom} fill="transparent" stroke="none" />
                {month.shareMinor > 0 && (
                  <rect x={x} y={y} width={barWidth} height={Math.max(barHeight, 2)} rx="3" fill="var(--color-accent)" />
                )}
                {showAmounts && month.shareMinor > 0 && (
                  <text x={x + barWidth / 2} y={y - 7} textAnchor="middle" fontSize="13" fill="var(--color-ink)" className="tabular">
                    {wholeRupees(month.shareMinor)}
                  </text>
                )}
                {index % labelEvery === 0 && (
                  <text x={x + barWidth / 2} y={height - 8} textAnchor="middle" fontSize="13" fill="var(--color-ink-soft)">
                    {MONTHS[Number(month.month.slice(5, 7)) - 1]}
                  </text>
                )}
              </g>
            )
          })}
        </svg>
        </div>
        <details className="mt-3">
          <summary className="cursor-pointer rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4">
            Show these figures as a table
          </summary>
          <table className="mt-3 w-full text-left">
            <caption className="sr-only">Your share for each month</caption>
            <thead>
              <tr className="border-b border-line text-sm text-ink-soft">
                <th scope="col" className="py-2 font-semibold">
                  Month
                </th>
                <th scope="col" className="py-2 text-right font-semibold">
                  Your share
                </th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {months.map((month) => (
                <tr key={month.month}>
                  <th scope="row" className="py-2 font-normal text-ink">
                    {monthName(month.month, true)}
                  </th>
                  <td className="py-2 text-right">
                    <Amount minor={month.shareMinor} />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </details>
      </Card>
    </section>
  )
}

/** Where the viewer's own share of spending went: by category, by month and by circle. */
export function InsightsPage() {
  const circles = useCircles()
  const [choice, setChoice] = useState<RangeChoice>('LAST_6')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState(todayIso())
  const [circleId, setCircleId] = useState(ALL)

  const customProblem = choice === 'CUSTOM' ? rangeProblem(from, to) : null
  const range = choice === 'CUSTOM' ? (customProblem ? null : { from, to }) : presetRange(choice)
  const insights = useInsights(range, circleId === ALL ? null : circleId)

  const data = insights.data

  return (
    <div className="flex flex-col gap-8">
      <header className="flex flex-col gap-2">
        <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Insights</h1>
        <p className="max-w-prose text-ink-soft">
          Where your own share of the spending went. Payments between people are not spending, so they are left out.
        </p>
      </header>

      <div className="flex flex-col gap-4">
        <ChoiceChips label="Period" value={choice} onChange={setChoice} options={RANGE_OPTIONS} />
        {choice === 'CUSTOM' && (
          <div className="grid grid-cols-2 gap-3">
            <TextField label="From" type="date" min="2000-01-01" max={todayIso()} value={from} onChange={(e) => setFrom(e.target.value)} />
            <TextField
              label="To"
              type="date"
              min="2000-01-01"
              value={to}
              onChange={(e) => setTo(e.target.value)}
              error={from !== '' && to !== '' ? (customProblem ?? undefined) : undefined}
            />
          </div>
        )}
        {/* With one circle or none there is nothing to choose between. */}
        {(circles.data?.length ?? 0) > 1 && (
          <ChoiceChips
            label="Circle"
            value={circleId}
            onChange={setCircleId}
            options={[{ value: ALL, label: 'All circles' }, ...(circles.data ?? []).map((c) => ({ value: c.id, label: c.name }))]}
          />
        )}
      </div>

      {range === null ? (
        <EmptyState title="Choose a period">Pick the two dates to see your spending between them.</EmptyState>
      ) : insights.isPending ? (
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6" aria-busy="true">
          <Skeleton className="h-11 w-1/2" />
          <Skeleton className="h-6 w-full" />
          <Skeleton className="h-6 w-2/3" />
        </Card>
      ) : insights.isError || !data ? (
        <ErrorState title="We couldn't load your insights." onRetry={() => insights.refetch()} retrying={insights.isFetching}>
          {messageOf(insights.error)}
        </ErrorState>
      ) : (
        <>
          <Card className="px-5 py-5 sm:px-6">
            <h2 className="font-sans text-sm font-semibold text-ink-soft">Your share</h2>
            <p className="tabular font-display text-[40px] leading-[46px] text-ink">{formatMoney(data.totalShareMinor)}</p>
            <p className="mt-1 text-sm text-ink-soft">
              {formatDate(data.from)} to {formatDate(data.to)}
            </p>
          </Card>

          {data.totalShareMinor === 0 ? (
            <EmptyState title="No spending in this period">
              Expenses you have a share in will be counted here, by the date of the expense.
            </EmptyState>
          ) : (
            <>
              <ByCategory data={data} />
              <ByMonth data={data} />
              <section className="flex flex-col gap-4" aria-labelledby="by-circle">
                <h2 id="by-circle" className={sectionTitle}>
                  By circle
                </h2>
                <Card className="px-5 py-2 sm:px-6">
                  <div className="divide-y divide-line">
                    {data.byCircle.map((row) => (
                      <LedgerRow key={row.circleId} label={row.circleName} value={<Amount minor={row.shareMinor} className="font-semibold" />} />
                    ))}
                  </div>
                </Card>
              </section>
            </>
          )}
        </>
      )}

      <p className="border-t border-line pt-6 text-sm text-ink-soft">
        Want the figures behind this?{' '}
        <Link to="/account" className="rounded-sm font-semibold text-accent-ink underline underline-offset-4">
          Download your data from your account
        </Link>
      </p>
    </div>
  )
}
