import { useEffect, useState, useCallback } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { Plus, ChevronLeft, ChevronRight } from 'lucide-react'
import { cn } from '@/lib/utils'
import { formatCurrency, formatDate, truncateId } from '@/lib/formatters'
import {
  listPayments,
  createPayment,
  type Payment,
  type PaymentStatus,
} from '@/lib/api'
import { PaymentStatusBadge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

type StatusFilter = PaymentStatus | 'ALL'

const STATUS_TABS: { value: StatusFilter; label: string }[] = [
  { value: 'ALL', label: 'All' },
  { value: 'SUCCEEDED', label: 'Succeeded' },
  { value: 'PENDING', label: 'Pending' },
  { value: 'PROCESSING', label: 'Processing' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'REFUNDED', label: 'Refunded' },
]

function fraudScoreClass(score: number): string {
  if (score >= 70) return 'text-red-600'
  if (score >= 30) return 'text-amber-600'
  return 'text-green-600'
}

export function PaymentsPage() {
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const [statusFilter, setStatusFilter] = useState<StatusFilter>(() => {
    const s = searchParams.get('status')?.toUpperCase()
    const valid: StatusFilter[] = ['SUCCEEDED', 'PENDING', 'PROCESSING', 'FAILED', 'REFUNDED', 'PARTIALLY_REFUNDED']
    return valid.includes(s as StatusFilter) ? (s as StatusFilter) : 'ALL'
  })
  const [payments, setPayments] = useState<Payment[]>([])
  const [totalPages, setTotalPages] = useState(0)
  const [totalElements, setTotalElements] = useState(0)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [showNewModal, setShowNewModal] = useState(false)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const result = await listPayments(
        page,
        20,
        statusFilter === 'ALL' ? undefined : statusFilter,
      )
      setPayments(result.content)
      setTotalPages(result.totalPages)
      setTotalElements(result.totalElements)
    } catch {
      setError('Failed to load payments.')
    } finally {
      setLoading(false)
    }
  }, [page, statusFilter])

  useEffect(() => { document.title = 'Payments — FinFlow' }, [])
  useEffect(() => { load() }, [load])

  function handleStatusChange(s: StatusFilter) {
    setStatusFilter(s)
    setPage(0)
  }

  return (
    <div>
      <div className="page-header flex items-start justify-between">
        <div>
          <h1 className="page-title">Payments</h1>
          <p className="page-subtitle">All transactions with status filter and detail view</p>
        </div>
        <Button
          onClick={() => setShowNewModal(true)}
          size="sm"
          className="mt-0.5 flex items-center gap-1.5"
        >
          <Plus size={14} />
          New Payment
        </Button>
      </div>

      <div className="p-8 space-y-5">
        {error && (
          <div className="rounded-md bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm">
            {error}
          </div>
        )}

        {/* Status filter tabs */}
        <div className="flex items-center gap-1">
          {STATUS_TABS.map((tab) => (
            <button
              key={tab.value}
              onClick={() => handleStatusChange(tab.value)}
              className={cn(
                'px-3 py-1.5 rounded-md text-xs font-medium transition-colors border',
                statusFilter === tab.value
                  ? 'bg-indigo-50 text-indigo-700 border-indigo-200'
                  : 'text-slate-500 hover:text-slate-700 hover:bg-slate-50 border-transparent',
              )}
            >
              {tab.label}
            </button>
          ))}
        </div>

        {/* Payments table */}
        <div className="bg-white rounded-lg border border-border shadow-sm overflow-hidden">
          {loading ? (
            <div className="divide-y divide-border">
              {Array.from({ length: 8 }).map((_, i) => (
                <div key={i} className="px-5 py-3.5 flex items-center gap-4 animate-pulse">
                  <div className="h-3.5 bg-slate-100 rounded w-20" />
                  <div className="h-3.5 bg-slate-100 rounded w-24" />
                  <div className="h-3.5 bg-slate-100 rounded w-10" />
                  <div className="h-5 bg-slate-100 rounded w-16 ml-auto" />
                  <div className="h-3.5 bg-slate-100 rounded w-24" />
                </div>
              ))}
            </div>
          ) : payments.length === 0 ? (
            <p className="px-5 py-12 text-center text-sm text-slate-400">
              No payments found
              {statusFilter !== 'ALL' ? ` with status ${statusFilter.toLowerCase()}` : ''}.
            </p>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-500 uppercase tracking-wider bg-slate-50/50">
                  <th className="px-5 py-2.5 text-left font-medium">ID</th>
                  <th className="px-5 py-2.5 text-right font-medium">Amount</th>
                  <th className="px-5 py-2.5 text-left font-medium">Currency</th>
                  <th className="px-5 py-2.5 text-left font-medium">Status</th>
                  <th className="px-5 py-2.5 text-right font-medium">Fraud</th>
                  <th className="px-5 py-2.5 text-left font-medium">Description</th>
                  <th className="px-5 py-2.5 text-left font-medium">Created</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {payments.map((p) => (
                  <tr
                    key={p.id}
                    onClick={() => navigate(`/payments/${p.id}`)}
                    className="hover:bg-slate-50 cursor-pointer transition-colors"
                  >
                    <td className="px-5 py-3 tabular text-slate-500 text-xs">{truncateId(p.id)}</td>
                    <td className="px-5 py-3 text-right font-medium text-slate-900 tabular">
                      {formatCurrency(p.amount, p.currency)}
                    </td>
                    <td className="px-5 py-3 text-slate-500 text-xs">{p.currency}</td>
                    <td className="px-5 py-3">
                      <PaymentStatusBadge status={p.status} />
                    </td>
                    <td className={`px-5 py-3 text-right tabular text-xs font-medium ${fraudScoreClass(p.fraudScore)}`}>
                      {p.fraudScore}
                    </td>
                    <td className="px-5 py-3 text-slate-600 text-xs max-w-[180px] truncate">
                      {p.description ?? '—'}
                    </td>
                    <td className="px-5 py-3 text-slate-500 text-xs">{formatDate(p.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}

          {/* Pagination */}
          {!loading && totalPages > 1 && (
            <div className="px-5 py-3 border-t border-border flex items-center justify-between text-xs text-slate-500">
              <span>
                {totalElements.toLocaleString()} total · page {page + 1} of {totalPages}
              </span>
              <div className="flex items-center gap-1">
                <button
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                  disabled={page === 0}
                  className="p-1.5 rounded hover:bg-slate-100 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
                >
                  <ChevronLeft size={14} />
                </button>
                <button
                  onClick={() => setPage((p) => Math.min(totalPages - 1, p + 1))}
                  disabled={page >= totalPages - 1}
                  className="p-1.5 rounded hover:bg-slate-100 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
                >
                  <ChevronRight size={14} />
                </button>
              </div>
            </div>
          )}
        </div>
      </div>

      {showNewModal && (
        <NewPaymentModal
          onClose={() => setShowNewModal(false)}
          onSuccess={() => {
            setShowNewModal(false)
            load()
          }}
        />
      )}
    </div>
  )
}

function NewPaymentModal({
  onClose,
  onSuccess,
}: {
  onClose: () => void
  onSuccess: () => void
}) {
  const [amountStr, setAmountStr] = useState('')
  const [currency, setCurrency] = useState('USD')
  const [description, setDescription] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const dollars = parseFloat(amountStr)
    if (isNaN(dollars) || dollars <= 0) {
      setError('Amount must be a positive number.')
      return
    }
    const cents = Math.round(dollars * 100)
    const idempotencyKey = crypto.randomUUID()
    setSubmitting(true)
    setError(null)
    try {
      await createPayment(cents, currency.toUpperCase(), description, idempotencyKey)
      onSuccess()
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { error?: string } } })?.response?.data?.error
      setError(msg ?? 'Failed to create payment.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center">
      <div className="absolute inset-0 bg-black/30 backdrop-blur-sm" onClick={onClose} />
      <div className="relative bg-white rounded-lg shadow-xl border border-border w-full max-w-md p-6">
        <h2 className="text-base font-semibold text-slate-900 mb-1">New Payment</h2>
        <p className="text-xs text-slate-500 mb-5">Simulate a payment through the API</p>

        {error && (
          <div className="mb-4 rounded-md bg-red-50 border border-red-200 text-red-700 px-3 py-2 text-xs">
            {error}
          </div>
        )}

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-2 gap-3">
            <div className="space-y-1.5">
              <Label htmlFor="amount">Amount</Label>
              <Input
                id="amount"
                type="number"
                step="0.01"
                min="0.01"
                placeholder="0.00"
                value={amountStr}
                onChange={(e) => setAmountStr(e.target.value)}
                required
                className="tabular"
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="currency">Currency</Label>
              <Input
                id="currency"
                value={currency}
                onChange={(e) => setCurrency(e.target.value.toUpperCase().slice(0, 3))}
                placeholder="USD"
                maxLength={3}
                className="uppercase tabular"
              />
            </div>
          </div>

          <div className="space-y-1.5">
            <Label htmlFor="description">Description</Label>
            <Input
              id="description"
              placeholder="Payment description (optional)"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
            />
          </div>

          <div className="flex items-center justify-end gap-2 pt-1">
            <Button type="button" variant="outline" size="sm" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" size="sm" disabled={submitting}>
              {submitting ? 'Creating…' : 'Create Payment'}
            </Button>
          </div>
        </form>
      </div>
    </div>
  )
}
