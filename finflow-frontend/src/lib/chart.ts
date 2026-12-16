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
    if (p.status !== 'SUCCEEDED' && p.status !== 'PARTIALLY_REFUNDED' && p.status !== 'REFUNDED') continue
    const created = new Date(p.createdAt)
    const day = new Date(created.getFullYear(), created.getMonth(), created.getDate()).getTime()
    byDay.set(day, (byDay.get(day) ?? 0) + p.amount)
  }
  return Array.from(byDay.entries())
    .sort(([a], [b]) => a - b)
    .map(([day, cents]) => ({
      date: new Date(day).toLocaleDateString('en-US', { month: 'short', day: 'numeric' }),
      amount: Math.round(cents / 100),
    }))
}
