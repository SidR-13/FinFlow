import axios from 'axios'
import { useAuthStore } from '@/store/authStore'
import { endsSession } from './session'

export const API_BASE = import.meta.env.VITE_API_URL ?? 'http://localhost:8080'

const api = axios.create({
  baseURL: API_BASE,
})

api.interceptors.request.use((config) => {
  const token = useAuthStore.getState().token
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// A refused token ends the session at once. endsSession() excludes the login calls themselves,
// where a 401 only means the password was wrong.
api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (endsSession(error.response?.status, error.config?.url)) {
      useAuthStore.getState().clearAuth()
      window.location.href = '/login'
    }
    return Promise.reject(error)
  },
)

export default api

// ── Types ─────────────────────────────────────────────────────────────────────

export interface MetricsOverview {
  totalVolumeCents: number
  successfulPayments: number
  failedPayments: number
  totalPayments: number
  successRate: number
  fraudAlerts: number
  balanceCents: number
  refundedPayments: number
  refundedCents: number
}

export type PaymentStatus =
  'PENDING' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'REFUNDED' | 'PARTIALLY_REFUNDED'

export interface Payment {
  id: string
  merchantId: string
  amount: number
  currency: string
  status: PaymentStatus
  idempotencyKey: string
  description: string | null
  metadata: string | null
  fraudScore: number
  fraudFlags: string[]
  createdAt: string
  updatedAt: string
  refundableAmount?: number // only on a single payment
}

export interface LedgerEntry {
  id: string
  paymentId: string
  accountType: string
  entryType: string
  amount: number
  currency: string
  description: string | null
  createdAt: string
}

export interface SpringPage<T> {
  content: T[]
  totalPages: number
  totalElements: number
  number: number
  size: number
  numberOfElements: number
}

// ── API functions ─────────────────────────────────────────────────────────────

export async function getMetrics(): Promise<MetricsOverview> {
  const { data } = await api.get<MetricsOverview>('/api/v1/metrics/overview')
  return data
}

export async function listPayments(
  page: number,
  size: number,
  status?: PaymentStatus,
): Promise<SpringPage<Payment>> {
  const params: Record<string, unknown> = { page, size, sort: 'createdAt,desc' }
  // "Succeeded" includes partially refunded payments, as the dashboard counts them.
  if (status) params.status = status === 'SUCCEEDED' ? 'SUCCEEDED,PARTIALLY_REFUNDED' : status
  const { data } = await api.get<SpringPage<Payment>>('/api/v1/payments', { params })
  return data
}

export async function getPayment(id: string): Promise<Payment> {
  const { data } = await api.get<Payment>(`/api/v1/payments/${id}`)
  return data
}

export async function getLedgerForPayment(id: string): Promise<LedgerEntry[]> {
  const { data } = await api.get<LedgerEntry[]>(`/api/v1/ledger/${id}`)
  return data
}

export async function refundPayment(id: string, amount: number, reason: string): Promise<unknown> {
  const { data } = await api.post(`/api/v1/payments/${id}/refund`, { amount, reason })
  return data
}

export async function createPayment(
  amount: number,
  currency: string,
  description: string,
  idempotencyKey: string,
): Promise<Payment> {
  const { data } = await api.post<Payment>(
    '/api/v1/payments',
    { amount, currency, description },
    { headers: { 'Idempotency-Key': idempotencyKey } },
  )
  return data
}

export interface WebhookEvent {
  id: string
  merchantId: string
  paymentId: string
  eventType: string
  status: 'PENDING' | 'DELIVERED' | 'FAILED' | 'DEAD_LETTER'
  attempts: number
  nextRetryAt: string | null
  createdAt: string
}

export interface ApiKey {
  id: string
  prefix: string
  active: boolean
  lastUsedAt: string | null
  createdAt: string
}

export interface ApiKeyCreated {
  id: string
  prefix: string
  apiKey: string
  createdAt: string
}

export async function listLedger(page: number, size: number): Promise<SpringPage<LedgerEntry>> {
  const { data } = await api.get<SpringPage<LedgerEntry>>('/api/v1/ledger', {
    params: { page, size, sort: 'createdAt,desc' },
  })
  return data
}

export async function getLedgerBalance(): Promise<{ balanceCents: number; currency: string }> {
  const { data } = await api.get<{ balanceCents: number; currency: string }>(
    '/api/v1/ledger/balance',
  )
  return data
}

export async function listFraudAlerts(
  page: number,
  size: number,
  minScore?: number,
): Promise<SpringPage<Payment>> {
  const params: Record<string, unknown> = { page, size }
  if (minScore !== undefined) params.minScore = minScore
  const { data } = await api.get<SpringPage<Payment>>('/api/v1/fraud/alerts', { params })
  return data
}

export async function listWebhookEvents(
  page: number,
  size: number,
): Promise<SpringPage<WebhookEvent>> {
  const { data } = await api.get<SpringPage<WebhookEvent>>('/api/v1/webhooks/events', {
    params: { page, size },
  })
  return data
}

export async function retryWebhookEvent(id: string): Promise<WebhookEvent> {
  const { data } = await api.post<WebhookEvent>(`/api/v1/webhooks/events/${id}/retry`)
  return data
}

export async function configWebhook(
  webhookUrl: string,
  webhookSecret: string,
): Promise<{ webhookUrl: string; message: string }> {
  const { data } = await api.post<{ webhookUrl: string; message: string }>(
    '/api/v1/webhooks/config',
    { webhookUrl, webhookSecret },
  )
  return data
}

export async function listApiKeys(): Promise<ApiKey[]> {
  const { data } = await api.get<ApiKey[]>('/api/v1/keys')
  return data
}

export async function createApiKey(): Promise<ApiKeyCreated> {
  const { data } = await api.post<ApiKeyCreated>('/api/v1/keys')
  return data
}

export async function deleteApiKey(id: string): Promise<void> {
  await api.delete(`/api/v1/keys/${id}`)
}
