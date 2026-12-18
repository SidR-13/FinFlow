import { test, expect } from '@playwright/test'
import { endsSession } from '../src/lib/session'

test('a refused token ends the session', () => {
  expect(endsSession(401, '/api/v1/payments')).toBe(true)
})

test('a refused login does not: there is no session yet, and the error must stay on screen', () => {
  expect(endsSession(401, '/api/auth/login')).toBe(false)
})

test('other failures do not', () => {
  for (const status of [403, 429, 500, undefined])
    expect(endsSession(status, '/api/v1/payments')).toBe(false)
})
