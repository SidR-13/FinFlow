import { test, expect } from '@playwright/test'
import { nav, settled } from '../e2e/fixtures'

// Login, the dashboard and its chart, the payments list and one payment's detail page.
// It reads only: nothing is created or changed. The login is the fake merchant made by scripts/demo.sh.
const email = process.env.DEMO_EMAIL ?? 'owner@demo-store.example'
const password = process.env.DEMO_PASSWORD ?? 'demo-store-pass'

test('dashboard clip', async ({ page }) => {
  await page.goto('/login')
  await page.waitForTimeout(1_200)
  await page.getByPlaceholder('merchant@company.com').pressSequentially(email, { delay: 45 })
  await page.getByPlaceholder('••••••••').pressSequentially(password, { delay: 45 })
  await page.waitForTimeout(400)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/dashboard$/)
  await settled(page)
  await page.waitForTimeout(2_200) // the chart draws itself over 1.5 s
  await page.mouse.move(640, 560)
  await page.mouse.move(930, 520, { steps: 25 })
  await page.waitForTimeout(1_200)

  await nav(page, 'Payments')
  await page.waitForTimeout(1_800)
  // A partly refunded payment has ledger entries for the sale and for the refund.
  await page.locator('tbody tr', { hasText: 'Partial Refund' }).first().click()
  await expect(page.getByText('Payment Summary')).toBeVisible()
  await settled(page)
  await page.waitForTimeout(1_800)
  await page.mouse.wheel(0, 500)
  await page.waitForTimeout(2_200)
})
