import { createHmac, randomBytes } from 'node:crypto'
import { execFileSync, spawn } from 'node:child_process'
import { createServer, type Server } from 'node:http'
import {
  test,
  expect,
  settled,
  shot,
  demoLogin,
  nav,
  onPage,
  createPayment,
  STREAM_CANCELLED,
} from './fixtures'

const RECEIVER_PORT = 4599
const SECRET = randomBytes(24).toString('hex')
const received: { body: string; signature: string; delivery: string }[] = []
let receiver: Server

test.beforeAll(async () => {
  receiver = createServer((req, res) => {
    let body = ''
    req.on('data', (c) => (body += c))
    req.on('end', () => {
      received.push({
        body,
        signature: String(req.headers['x-finflow-signature']),
        delivery: String(req.headers['x-finflow-delivery']),
      })
      res.end('ok')
    })
  })
  await new Promise<void>((ok) => receiver.listen(RECEIVER_PORT, '127.0.0.1', ok))
})
test.afterAll(() => receiver.close())

const usd = (cents: number) =>
  new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(cents / 100)
const stamp = () => Date.now().toString(36)

test('01 login with demo button, sign out, signed-out redirect', async ({ watch, page }) => {
  watch.expectProblem(STREAM_CANCELLED) // this test signs out
  await page.goto('/login')
  await shot(page, '01a-login')

  // A wrong password says so and stays put: no sign-out redirect, which would reload the page.
  watch.expectProblem(/^http 401: POST \S+\/api\/auth\/login$/)
  watch.expectProblem(/^console\.error: .*status of 401/)
  await page.getByLabel('Email').fill('demo@finflow.dev')
  await page.getByLabel('Password').fill('not-the-password')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.waitForTimeout(1_500) // long enough for a redirect to have happened
  await expect(page.getByText('Invalid credentials')).toBeVisible()
  await expect(page.getByLabel('Email')).toHaveValue('demo@finflow.dev')
  await demoLogin(page)
  await page.getByTitle('Sign out').click()
  await expect(page).toHaveURL(/\/login$/)
  for (const path of ['/dashboard', '/payments', '/ledger', '/fraud', '/webhooks', '/keys']) {
    await page.goto(path)
    await expect(page, path).toHaveURL(/\/login$/)
  }
  await shot(page, '01b-signed-out-redirect')

  // A session whose token the server no longer accepts is signed out by the first request.
  watch.expectProblem(/^http 401: /)
  watch.expectProblem(/^console\.error: .*status of 401/)
  // Each refused request redirects, so a second one cancels the first redirect and its sibling request.
  watch.expectProblem(/^requestfailed: GET \S+\/login net::ERR_ABORTED$/)
  watch.expectProblem(/^requestfailed: GET \S+\/api\/v1\/payments\?\S+ net::ERR_ABORTED$/)
  await page.evaluate(() =>
    localStorage.setItem(
      'finflow-auth',
      JSON.stringify({
        state: {
          token: 'no-longer-valid',
          merchantId: 'x',
          email: 'demo@finflow.dev',
          name: 'Demo Corp',
        },
        version: 0,
      }),
    ),
  )
  await page.goto('/payments')
  await expect(page).toHaveURL(/\/login$/)
})

async function saveWebhook(page: import('@playwright/test').Page, url: string) {
  await nav(page, 'Webhooks')
  await page.getByLabel('Endpoint URL').fill(url)
  await page.getByLabel(/Signing Secret/).fill(SECRET)
  await page.getByRole('button', { name: 'Save Configuration' }).click()
  await expect(page.getByText('Configuration saved successfully.')).toBeVisible()
  await settled(page)
}

// Runs before the other tests create payments, so that their events go to the local receiver.
test('02 webhooks: save URL and secret, events list, retry', async ({ watch, page }) => {
  watch.expectProblem(STREAM_CANCELLED) // this test reloads
  test.setTimeout(90_000)
  await demoLogin(page)
  // Make a delivery of our own fail, so there is something to retry on every run.
  await saveWebhook(page, 'http://127.0.0.1:9/unreachable')
  const payment = await createPayment(page, '1', `e2e webhook ${stamp()}`)
  const row = page.locator('tbody tr').filter({ hasText: payment.id.slice(0, 8) })
  await nav(page, 'Webhooks')
  await expect(async () => {
    await page.reload()
    await settled(page)
    await expect(row).toContainText('Failed', { timeout: 1_000 })
  }).toPass({ timeout: 45_000 })
  await shot(page, '02a-webhooks-delivery-failed')

  await saveWebhook(page, `http://127.0.0.1:${RECEIVER_PORT}/hook`)
  await shot(page, '02b-webhooks-saved', ['#webhook-secret'])
  await row.getByRole('button', { name: 'Retry' }).click()
  await expect(row).toContainText('Delivered')
  const delivery = received.find((d) => d.body.includes(payment.id))
  expect(delivery, 'the local receiver got the retried event').toBeTruthy()
  expect(delivery!.signature).toBe(
    'sha256=' + createHmac('sha256', SECRET).update(delivery!.body).digest('hex'),
  )
  await shot(page, '02c-webhooks-retried')
})

test('03 dashboard: cards, charts, refresh, card links', async ({ page }) => {
  const overview = page.waitForResponse((r) => r.url().includes('/api/v1/metrics/overview'))
  await demoLogin(page)
  const m = await (await overview).json()
  const card = (label: string) =>
    page
      .locator('main')
      .getByText(label, { exact: true })
      .first()
      .locator('xpath=ancestor::div[contains(@class,"rounded")][1]')
  await expect(card('Total Volume')).toContainText(usd(m.totalVolumeCents))
  await expect(card('Successful')).toContainText(m.successfulPayments.toLocaleString('en-US'))
  await expect(card('Failed')).toContainText(m.failedPayments.toLocaleString('en-US'))
  await expect(card('Fraud Alerts')).toContainText(m.fraudAlerts.toLocaleString('en-US'))
  await expect(page.locator('.recharts-surface').first()).toBeVisible()
  expect
    .soft(
      await page
        .locator('.recharts-rectangle, .recharts-area-area, .recharts-line-curve, .recharts-sector')
        .count(),
      'chart marks',
    )
    .toBeGreaterThan(0)
  // One dot per day, and the newest day is labelled like the newest payment in the table below it.
  await expect(page.getByText('Last 100 payments, by day, before refunds')).toBeVisible()
  const recent = page.locator('table').filter({ hasText: 'Currency' })
  const newest = (await recent.locator('tbody tr').first().locator('td').last().innerText()).split(
    ',',
  )[0]
  expect(await page.locator('.recharts-area-dot').count(), 'dots').toBeGreaterThan(0)
  await expect(page.locator('.recharts-xAxis-tick-labels')).toContainText(newest)
  await shot(page, '03-dashboard')

  const refreshed = page.waitForResponse((r) => r.url().includes('/api/v1/metrics/overview'))
  await page.getByTitle('Refresh').click()
  expect((await refreshed).status()).toBe(200)
  await settled(page)

  // "Refunded" appears as a figure and as a row of the breakdown, and nothing refunded is "Other".
  await expect(page.locator('main').getByText('Refunded', { exact: true })).toHaveCount(2)
  await expect(page.locator('main')).toContainText(usd(m.refundedCents))
  await expect(page.getByText('Success Rate', { exact: true }).locator('..')).toContainText(
    `${m.successRate.toFixed(1)}%`,
  )
  await expect(page.getByText('Success Rate', { exact: true }).locator('../..')).toContainText(
    'Includes refunded payments',
  )
  expect(m.successRate).toBeCloseTo(
    ((m.successfulPayments + m.refundedPayments) / m.totalPayments) * 100,
    6,
  )
  expect(
    m.totalPayments - m.successfulPayments - m.failedPayments - m.refundedPayments,
    'pending or other',
  ).toBe(
    await page.evaluate(async () =>
      Number(
        Array.from(document.querySelectorAll('main span')).find(
          (e) => e.textContent === 'Pending / Other',
        )!.nextElementSibling!.firstElementChild!.textContent,
      ),
    ),
  )

  // Partially refunded payments count as successful, so that list shows both.
  for (const [label, url, badges] of [
    ['Successful', /status=SUCCEEDED/, ['Succeeded', 'Partial Refund']],
    ['Failed', /status=FAILED/, ['Failed']],
  ] as const) {
    await nav(page, 'Dashboard')
    await settled(page)
    await card(label).click()
    await expect(page).toHaveURL(url)
    await onPage(page, 'Payments')
    await settled(page)
    for (const text of await page.locator('tbody tr td:nth-child(4)').allInnerTexts())
      expect(badges).toContain(text)
  }
  await nav(page, 'Dashboard')
  await settled(page)
  await card('Fraud Alerts').click()
  await expect(page).toHaveURL(/\/fraud$/)
  await onPage(page, 'Fraud Alerts')

  // Live metrics: a payment made in another tab reaches the open dashboard without a refresh.
  await nav(page, 'Dashboard')
  const successful = card('Successful').locator('.metric-value')
  const count = Number((await successful.innerText()).replace(/,/g, ''))
  const other = await page.context().newPage()
  await other.goto('/payments')
  await createPayment(other, '1', `e2e live ${stamp()}`)
  await other.close()
  await expect(successful).toHaveText((count + 1).toLocaleString('en-US'), { timeout: 15_000 })
  await shot(page, '03b-dashboard-live-update')
})

test('04 payments: filters, paging, detail page, browser Back', async ({ page }) => {
  await demoLogin(page)
  await nav(page, 'Payments')
  await settled(page)
  await shot(page, '04a-payments')
  for (const tab of ['Succeeded', 'Pending', 'Processing', 'Failed', 'Refunded', 'All']) {
    const listed = page.waitForResponse((r) => r.url().includes('/api/v1/payments?'))
    await page.locator('main').getByRole('button', { name: tab, exact: true }).click()
    const { content } = await (await listed).json()
    await settled(page)
    if (content.length === 0) {
      await expect(
        page.getByText(`No payments found with status ${tab.toLowerCase()}.`),
      ).toBeVisible()
    } else {
      await expect(page.locator('tbody tr')).toHaveCount(content.length)
      const allowed = tab === 'Succeeded' ? ['Succeeded', 'Partial Refund'] : [tab]
      if (tab !== 'All')
        for (const text of await page.locator('tbody tr td:nth-child(4)').allInnerTexts())
          expect(allowed).toContain(text)
    }
  }
  const pager = page.getByText(/page \d+ of \d+/)
  await expect(pager).toContainText('page 1 of')
  const firstId = await page.locator('tbody tr td').first().innerText()
  await pager.locator('..').locator('button').nth(1).click()
  await expect(pager).toContainText('page 2 of')
  await settled(page)
  await expect(page.locator('tbody tr td').first()).not.toHaveText(firstId)
  await pager.locator('..').locator('button').nth(0).click()
  await expect(pager).toContainText('page 1 of')
  await settled(page)

  await page.locator('tbody tr').first().click()
  await expect(page).toHaveURL(/\/payments\/[0-9a-f-]{36}$/)
  await settled(page)
  await expect(page.getByText('Payment Summary')).toBeVisible()
  await shot(page, '04b-payment-detail')
  await page.goBack()
  await expect(page).toHaveURL(/\/payments$/)
  await expect(page.locator('h1')).toHaveText('Payments')
  await settled(page)
  await expect(page.locator('tbody tr').first()).toBeVisible()
})

test('05 create a $25 payment', async ({ page }) => {
  await demoLogin(page)
  const description = `e2e 25 ${stamp()}`
  const payment = await createPayment(page, '25', description)
  expect(payment.status).toBe('SUCCEEDED')
  const row = page.locator('tbody tr').filter({ hasText: description })
  await expect(row).toContainText('$25.00')
  await expect(row).toContainText('Succeeded')
  await shot(page, '05-created-25')
})

async function balance(page: import('@playwright/test').Page) {
  await nav(page, 'Dashboard')
  await settled(page)
  const response = page.waitForResponse((r) => r.url().includes('/api/v1/ledger/balance'))
  await nav(page, 'Ledger')
  const cents = (await (await response).json()).balanceCents as number
  await settled(page)
  await expect(page.getByText('Net Balance').locator('..')).toContainText(usd(cents))
  return cents
}

test('06 partial refund, reload, ledger entries', async ({ watch, page }) => {
  watch.expectProblem(STREAM_CANCELLED) // this test reloads
  await demoLogin(page)
  const payment = await createPayment(page, '25', `e2e refund ${stamp()}`)
  await page.locator('tbody tr').first().click()
  await expect(page).toHaveURL(new RegExp(payment.id))
  await settled(page)
  await expect(page.locator('tbody tr')).toHaveCount(2)
  await page.getByRole('button', { name: 'Issue Refund' }).click()
  await page.getByLabel(/Refund Amount/).fill('10')
  await page.getByRole('button', { name: 'Confirm Refund' }).click()
  await expect(page.getByText('Partial Refund').first()).toBeVisible()
  await expect(page.locator('tbody tr'), 'ledger is up to date without a reload').toHaveCount(4)
  await shot(page, '06a-refunded-before-reload')
  await page.reload()
  await settled(page)
  await expect(page.locator('tbody tr')).toHaveCount(4)
  await expect(page.locator('tbody tr').filter({ hasText: '$10.00' })).toHaveCount(2)
  await shot(page, '06b-refunded-after-reload')
  await page.getByRole('button', { name: 'Issue Refund' }).click()
  await expect(page.getByText(/Maximum refundable/)).toHaveText('Maximum refundable: $15.00')
  await expect(page.getByLabel(/Refund Amount/)).toHaveValue('15.00')
  await shot(page, '06c-refund-dialog-again')
})

test('07 ledger and balance', async ({ page }) => {
  await demoLogin(page)
  const before = await balance(page)
  const payment = await createPayment(page, '25', `e2e balance ${stamp()}`)
  expect(await balance(page), 'balance after a $25 payment').toBe(before + 2500)
  await page
    .locator('tbody tr')
    .filter({ hasText: payment.id.slice(0, 8) })
    .first()
    .click()
  await expect(page).toHaveURL(new RegExp(payment.id))
  await settled(page)
  await page.getByRole('button', { name: 'Issue Refund' }).click()
  await page.getByLabel(/Refund Amount/).fill('10')
  await page.getByRole('button', { name: 'Confirm Refund' }).click()
  await expect(page.getByText('Partial Refund').first()).toBeVisible()
  expect(await balance(page), 'balance after refunding $10').toBe(before + 1500)
  await shot(page, '07-ledger')
})

test('08 API keys: generate, copy, dismiss, revoke', async ({ watch, page, context }) => {
  watch.expectProblem(STREAM_CANCELLED) // this test reloads
  await context.grantPermissions(['clipboard-read', 'clipboard-write'])
  await demoLogin(page)
  await nav(page, 'API Keys')
  await settled(page)
  const rows = page.locator('tbody tr')
  const before = await rows.count()
  await page.getByRole('button', { name: 'New Key' }).click()
  const key = await page.locator('code').innerText()
  expect(key).toMatch(/^pk_live_/)
  await expect(rows).toHaveCount(before + 1)
  await page.getByRole('button', { name: 'Copy Key' }).click()
  await expect(page.getByRole('button', { name: 'Copied!' })).toBeVisible()
  expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(key)
  await shot(page, '08a-key-generated', ['code'])
  await page.getByRole('button', { name: 'Dismiss' }).click()
  await expect(page.locator('code')).toHaveCount(0)

  // Revoke only the key this test made.
  const prefixes = (await rows.locator('td:first-child').allInnerTexts()).map((t) =>
    t.replace(/•+/g, '').trim(),
  )
  const mine = prefixes.findIndex((p) => key.startsWith(p))
  expect(mine, 'the new key is listed').toBeGreaterThanOrEqual(0)
  const prefix = prefixes[mine]
  await rows.nth(mine).getByRole('button', { name: 'Revoke' }).click()
  await expect(
    rows.filter({ hasText: prefix }).getByRole('button', { name: 'Revoke' }),
  ).toHaveCount(0)
  await page.reload()
  await settled(page)
  await expect(
    rows.filter({ hasText: prefix }).getByRole('button', { name: 'Revoke' }),
  ).toHaveCount(0)
  await shot(page, '08b-key-revoked')
})

test('09 a $50,000 payment fails and appears under Fraud Alerts', async ({ page }) => {
  await demoLogin(page)
  const description = `e2e fraud ${stamp()}`
  const payment = await createPayment(page, '50000', description)
  expect(payment.status).toBe('FAILED')
  await expect(page.locator('tbody tr').filter({ hasText: description })).toContainText('Failed')
  await shot(page, '09a-fraud-payment')
  await nav(page, 'Fraud Alerts')
  await settled(page)
  const row = page.locator('tbody tr').filter({ hasText: payment.id.slice(0, 8) })
  await expect(row).toContainText('$50,000.00')
  await shot(page, '09b-fraud-alerts')
  await row.click()
  await expect(page).toHaveURL(new RegExp(payment.id))
  await settled(page)
  await expect(page.getByText('No ledger entries.')).toBeVisible()
})

const psql = (sql: string) =>
  execFileSync('docker', [
    'exec',
    'finflow-postgres',
    'psql',
    '-U',
    'finflow',
    '-d',
    'finflow',
    '-At',
    '-c',
    sql,
  ])
    .toString()
    .trim()

test('10 the 429 message appears after about 3 seconds', async ({ page, watch }, testInfo) => {
  watch.expectProblem(/^http 429: POST .*\/api\/v1\/payments$/)
  watch.expectProblem(/^console\.error: Failed to load resource: .*429/)
  await demoLogin(page)
  await nav(page, 'Payments')
  await settled(page)
  const description = `e2e busy ${stamp()}`
  await page.getByRole('button', { name: 'New Payment' }).click()
  await page.getByLabel('Amount').fill('25')
  await page.getByLabel('Description').fill(description)

  const lock = spawn(
    'docker',
    [
      'exec',
      'finflow-postgres',
      'psql',
      '-U',
      'finflow',
      '-d',
      'finflow',
      '-c',
      "SELECT pg_advisory_lock(hashtextextended(id::text, 0)), pg_sleep(60) FROM merchants WHERE email = 'demo@finflow.dev';",
    ],
    { stdio: 'ignore' },
  )
  try {
    await expect
      .poll(() => psql("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND granted"))
      .toBe('1')
    const started = Date.now()
    await page.getByRole('button', { name: 'Create Payment' }).click()
    await expect(
      page.getByText(
        'Too many payments are being processed for your account. This one was not created.',
      ),
    ).toBeVisible({ timeout: 10_000 })
    const seconds = (Date.now() - started) / 1000
    testInfo.annotations.push({
      type: 'seconds until the message',
      description: seconds.toFixed(2),
    })
    expect(seconds).toBeGreaterThan(2.5)
    expect(seconds).toBeLessThan(4.5)
    await shot(page, '10a-busy-message')
    expect(
      psql(`SELECT count(*) FROM payments WHERE description = '${description}'`),
      'nothing was created',
    ).toBe('0')
  } finally {
    psql(
      "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE query LIKE '%pg_sleep(60)%' AND pid <> pg_backend_pid()",
    )
    lock.kill()
  }
  // "Wait a few seconds and try again" must work.
  await page.getByRole('button', { name: 'Create Payment' }).click()
  await expect(page.locator('tbody tr').filter({ hasText: description })).toContainText('Succeeded')
  await shot(page, '10b-retry-succeeded')
})
