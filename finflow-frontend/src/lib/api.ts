import axios from 'axios'
import { useAuthStore } from '@/store/authStore'

const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL ?? 'http://localhost:8080',
})

api.interceptors.request.use((config) => {
  const token = useAuthStore.getState().token
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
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
}

export type PaymentStatus =
  | 'PENDING'
  | 'PROCESSING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'REFUNDED'
  | 'PARTIALLY_REFUNDED'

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
  if (status) params.status = status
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

export async function refundPayment(
  id: string,
  amount: number,
  reason: string,
): Promise<unknown> {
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
