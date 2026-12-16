import { test, expect } from '@playwright/test'
import { dailyVolume } from '../src/lib/chart'
import type { Payment, PaymentStatus } from '../src/lib/api'

const payment = (createdAt: string, amount: number, status: PaymentStatus = 'SUCCEEDED') =>
  ({ createdAt, amount, status }) as Payment

/** Days are the viewer's own calendar days, as in the tables. */
for (const [zone, expected] of [
  ['UTC', ['Dec 16', 'Dec 17']],
  ['America/New_York', ['Dec 16']],          // 01:00 UTC is still the 16th there
  ['Pacific/Auckland', ['Dec 17']],          // 21:59 UTC is already the 17th there
] as const) {
  test(`dates are not shifted in ${zone}`, () => {
    process.env.TZ = zone
    const days = dailyVolume([payment('2026-12-16T21:59:00Z', 2_500), payment('2026-12-17T01:00:00Z', 100)])
    expect(days.map((d) => d.date)).toEqual(expected)
    expect(days.reduce((sum, d) => sum + d.amount, 0)).toBe(26)
  })
}

test('refunded payments stay in the volume; failed ones do not', () => {
  process.env.TZ = 'UTC'
  const days = dailyVolume([
    payment('2026-12-16T10:00:00Z', 100, 'SUCCEEDED'),
    payment('2026-12-16T10:00:00Z', 200, 'PARTIALLY_REFUNDED'),
    payment('2026-12-16T10:00:00Z', 300, 'REFUNDED'),
    payment('2026-12-16T10:00:00Z', 900, 'FAILED'),
  ])
  expect(days).toEqual([{ date: 'Dec 16', amount: 6 }])
})
