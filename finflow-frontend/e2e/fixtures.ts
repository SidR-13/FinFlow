import { test as base, expect, type Page } from '@playwright/test'
import { mkdirSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const shots = fileURLToPath(new URL('./screenshots/', import.meta.url))

type Watch = { problems: string[]; expectProblem: (pattern: RegExp) => void }

/** Records console errors, page errors, failed requests and HTTP errors; any not declared fails the test. */
export const test = base.extend<{ watch: Watch }>({
  watch: [async ({ page }, use, testInfo) => {
    const problems: string[] = []
    // The dashboard cancels its live-metrics stream when it unmounts (and once more because React's
    // development mode mounts twice). Test 03 checks that the stream itself delivers.
    const expected: RegExp[] = [/^requestfailed: GET \S+\/api\/v1\/metrics\/stream net::ERR_ABORTED$/]
    page.on('console', (m) => {
      if (m.type() === 'error' || m.type() === 'warning') problems.push(`console.${m.type()}: ${m.text()}`)
    })
    page.on('pageerror', (e) => problems.push(`pageerror: ${e.message}`))
    page.on('requestfailed', (r) => problems.push(`requestfailed: ${r.method()} ${r.url()} ${r.failure()?.errorText}`))
    page.on('response', (r) => {
      if (r.status() >= 400) problems.push(`http ${r.status()}: ${r.request().method()} ${r.url()}`)
    })
    await use({ problems, expectProblem: (p) => expected.push(p) })
    mkdirSync(`${shots}problems`, { recursive: true })
    writeFileSync(`${shots}problems/${testInfo.title.slice(0, 2)}.json`, JSON.stringify(problems, null, 2))
    expect(problems.filter((p) => !expected.some((e) => e.test(p))), 'unexpected console or network errors').toEqual([])
  }, { auto: true }],
})

export { expect }

export async function settled(page: Page) {
  await expect(page.locator('.animate-pulse')).toHaveCount(0)
}

export async function shot(page: Page, name: string, mask: string[] = []) {
  await settled(page)
  await page.waitForTimeout(1_000) // let chart and page transitions finish
  await page.screenshot({ path: `${shots}${name}.png`, mask: mask.map((s) => page.locator(s)) })
}

export async function demoLogin(page: Page) {
  await page.goto('/login')
  await page.getByText('demo@finflow.dev').click()
  await expect(page).toHaveURL(/\/dashboard$/)
  await settled(page)
}

/** React Router 7 changes the URL before the new page has rendered, so wait for its heading. */
export const onPage = (page: Page, heading: string) => expect(page.locator('h1.page-title')).toHaveText(heading)

export async function nav(page: Page, name: string) {
  await page.locator('aside').getByRole('link', { name }).click()
  await onPage(page, name)
  await settled(page)
}

export async function createPayment(page: Page, dollars: string, description: string) {
  await nav(page, 'Payments')
  await page.getByRole('button', { name: 'New Payment' }).click()
  await page.getByLabel('Amount').fill(dollars)
  await page.getByLabel('Description').fill(description)
  const response = page.waitForResponse((r) => r.url().endsWith('/api/v1/payments') && r.request().method() === 'POST')
  await page.getByRole('button', { name: 'Create Payment' }).click()
  const payment = await (await response).json()
  await settled(page)
  return payment as { id: string; status: string }
}
