import type { Payment } from './api'

export interface ChartPoint {
  date: string
  amount: number
}

/** How many of the newest payments the chart is built from. */
export const CHART_PAYMENTS = 100

/**
 * Money charged per day, before refunds. A day is the viewer's own calendar day, as in the tables:
 * the label is made from the local Date, never by re-reading a "YYYY-MM-DD" string, which is UTC.
 */
export function dailyVolume(payments: Payment[]): ChartPoint[] {
  const byDay = new Map<number, number>() // local midnight -> cents
  for (const p of payments) {
    if (p.status !== 'SUCCEEDED' && p.status !== 'PARTIALLY_REFUNDED' && p.status !== 'REFUNDED')
      continue
    const created = new Date(p.createdAt)
    const day = new Date(created.getFullYear(), created.getMonth(), created.getDate()).getTime()
    byDay.set(day, (byDay.get(day) ?? 0) + p.amount)
  }
  if (byDay.size === 0) return []

  // Every calendar day from the first to the last, so that distance on the axis is time.
  // setDate, not "+ 24 hours": a day with a clock change is 23 or 25 hours long.
  const days = Array.from(byDay.keys())
  const last = Math.max(...days)
  const points: ChartPoint[] = []
  for (
    const day = new Date(Math.min(...days));
    day.getTime() <= last;
    day.setDate(day.getDate() + 1)
  ) {
    points.push({
      date: day.toLocaleDateString('en-US', { month: 'short', day: 'numeric' }),
      amount: Math.round((byDay.get(day.getTime()) ?? 0) / 100),
    })
  }
  return points
}
