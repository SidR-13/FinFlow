import { useEffect, useState } from 'react'
import { useParams, useNavigate } from 'react-router-dom'
import { ArrowLeft } from 'lucide-react'
import { formatCurrency, formatDate } from '@/lib/formatters'
import {
  getPayment,
  getLedgerForPayment,
  refundPayment,
  type Payment,
  type LedgerEntry,
} from '@/lib/api'
import { PaymentStatusBadge, FraudScoreBadge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

export function PaymentDetailPage() {
  const { id } = useParams<{ id: string }>()
  const navigate = useNavigate()
  const [payment, setPayment] = useState<Payment | null>(null)
  const [ledger, setLedger] = useState<LedgerEntry[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [showRefundModal, setShowRefundModal] = useState(false)

  useEffect(() => {
    if (!id) return
    setLoading(true)
    Promise.all([getPayment(id), getLedgerForPayment(id)])
      .then(([p, l]) => {
        setPayment(p)
        setLedger(l)
      })
      .catch(() => setError('Payment not found.'))
      .finally(() => setLoading(false))
  }, [id])

  if (loading) {
    return (
      <div>
        <div className="page-header">
          <div className="h-5 bg-slate-100 rounded animate-pulse w-40" />
        </div>
        <div className="p-8 space-y-4">
          {Array.from({ length: 3 }).map((_, i) => (
            <div key={i} className="h-36 bg-slate-100 rounded-lg animate-pulse" />
          ))}
        </div>
      </div>
    )
  }

  if (error || !payment) {
    return (
      <div>
        <div className="page-header">
          <h1 className="page-title">Payment Not Found</h1>
        </div>
        <div className="p-8">
          <div className="rounded-md bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm">
            {error ?? 'This payment does not exist or you do not have access.'}
          </div>
          <button
            onClick={() => navigate('/payments')}
            className="mt-4 text-sm text-indigo-600 hover:text-indigo-700"
          >
            Back to payments
          </button>
        </div>
      </div>
    )
  }

  const canRefund = payment.status === 'SUCCEEDED' || payment.status === 'PARTIALLY_REFUNDED'

  return (
    <div>
      <div className="page-header flex items-start justify-between">
        <div>
          <button
            onClick={() => navigate('/payments')}
            className="flex items-center gap-1 text-xs text-slate-400 hover:text-slate-600 mb-2 transition-colors"
          >
            <ArrowLeft size={12} />
            Back to payments
          </button>
          <h1 className="page-title tabular">{payment.id}</h1>
          <p className="page-subtitle">Payment detail and ledger entries</p>
        </div>
        {canRefund && (
          <Button
            variant="outline"
            size="sm"
            className="mt-6 text-red-600 border-red-200 hover:bg-red-50"
            onClick={() => setShowRefundModal(true)}
          >
            Issue Refund
          </Button>
        )}
      </div>

      <div className="p-8 space-y-6">
        {/* Payment summary */}
        <Section title="Payment Summary">
          <dl className="grid grid-cols-3 gap-x-6 gap-y-5">
            <Field label="Amount" value={formatCurrency(payment.amount, payment.currency)} mono />
            <Field label="Currency" value={payment.currency} />
            <Field label="Status" value={<PaymentStatusBadge status={payment.status} />} />
            <Field label="Description" value={payment.description ?? '—'} />
            <Field label="Created" value={formatDate(payment.createdAt)} />
            <Field label="Updated" value={formatDate(payment.updatedAt)} />
          </dl>
        </Section>

        {/* Fraud analysis */}
        <Section title="Fraud Analysis">
          <div className="flex items-center gap-3 mb-4">
            <span className="text-sm text-slate-600">Score:</span>
            <FraudScoreBadge score={payment.fraudScore} />
            <span className="text-xs text-slate-400">
              {payment.fraudScore >= 80
                ? 'High risk — review recommended'
                : payment.fraudScore >= 50
                  ? 'Medium risk'
                  : 'Low risk — no action needed'}
            </span>
          </div>
          {payment.fraudFlags.length > 0 ? (
            <ul className="space-y-1.5">
              {payment.fraudFlags.map((flag) => (
                <li key={flag} className="flex items-center gap-2 text-xs text-slate-600">
                  <span className="w-1.5 h-1.5 rounded-full bg-amber-400 flex-shrink-0" />
                  {flag}
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-xs text-slate-400">No fraud flags detected.</p>
          )}
        </Section>

        {/* Ledger entries */}
        <Section title="Ledger Entries">
          {ledger.length === 0 ? (
            <p className="text-sm text-slate-400">No ledger entries.</p>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-500 uppercase tracking-wider">
                  <th className="pb-2.5 text-left font-medium">Account</th>
                  <th className="pb-2.5 text-left font-medium">Entry Type</th>
                  <th className="pb-2.5 text-right font-medium">Amount</th>
                  <th className="pb-2.5 text-left font-medium">Description</th>
                  <th className="pb-2.5 text-left font-medium">Date</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {ledger.map((entry) => (
                  <tr key={entry.id}>
                    <td className="py-3 pr-4 text-slate-700 text-sm">
                      {entry.accountType.replace(/_/g, ' ')}
                    </td>
                    <td className="py-3 pr-4">
                      <span
                        className={`text-xs font-medium px-1.5 py-0.5 rounded ${
                          entry.entryType === 'CREDIT'
                            ? 'bg-green-50 text-green-700'
                            : 'bg-red-50 text-red-700'
                        }`}
                      >
                        {entry.entryType}
                      </span>
                    </td>
                    <td className="py-3 pr-4 text-right tabular font-medium text-slate-900">
                      {formatCurrency(entry.amount, entry.currency)}
                    </td>
                    <td className="py-3 pr-4 text-slate-500 text-xs">{entry.description ?? '—'}</td>
                    <td className="py-3 text-slate-500 text-xs">{formatDate(entry.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Section>
      </div>

      {showRefundModal && (
        <RefundModal
          payment={payment}
          onClose={() => setShowRefundModal(false)}
          onSuccess={() => {
            setShowRefundModal(false)
            getPayment(id!).then(setPayment)
          }}
        />
      )}
    </div>
  )
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div className="bg-white rounded-lg border border-border shadow-sm p-5">
      <h2 className="text-sm font-semibold text-slate-900 mb-4">{title}</h2>
      {children}
    </div>
  )
}

function Field({
  label,
  value,
  mono = false,
}: {
  label: string
  value: React.ReactNode
  mono?: boolean
}) {
  return (
    <div>
      <dt className="text-xs font-medium text-slate-500 uppercase tracking-wider mb-1">{label}</dt>
      <dd className={`text-sm text-slate-900 ${mono ? 'tabular' : ''}`}>{value}</dd>
    </div>
  )
}

function RefundModal({
  payment,
  onClose,
  onSuccess,
}: {
  payment: Payment
  onClose: () => void
  onSuccess: () => void
}) {
  const maxDollars = payment.amount / 100
  const [amountStr, setAmountStr] = useState(maxDollars.toFixed(2))
  const [reason, setReason] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const dollars = parseFloat(amountStr)
    if (isNaN(dollars) || dollars <= 0 || dollars > maxDollars) {
      setError(
        `Amount must be between $0.01 and ${formatCurrency(payment.amount, payment.currency)}.`,
      )
      return
    }
    const cents = Math.round(dollars * 100)
    setSubmitting(true)
    setError(null)
    try {
      await refundPayment(payment.id, cents, reason)
      onSuccess()
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { error?: string } } })?.response?.data?.error
      setError(msg ?? 'Failed to issue refund.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center">
      <div className="absolute inset-0 bg-black/30 backdrop-blur-sm" onClick={onClose} />
      <div className="relative bg-white rounded-lg shadow-xl border border-border w-full max-w-md p-6">
        <h2 className="text-base font-semibold text-slate-900 mb-1">Issue Refund</h2>
        <p className="text-xs text-slate-500 mb-5">
          Maximum refundable: {formatCurrency(payment.amount, payment.currency)}
        </p>

        {error && (
          <div className="mb-4 rounded-md bg-red-50 border border-red-200 text-red-700 px-3 py-2 text-xs">
            {error}
          </div>
        )}

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <Label htmlFor="refund-amount">Refund Amount ({payment.currency})</Label>
            <Input
              id="refund-amount"
              type="number"
              step="0.01"
              min="0.01"
              max={maxDollars.toFixed(2)}
              value={amountStr}
              onChange={(e) => setAmountStr(e.target.value)}
              required
              className="tabular"
            />
          </div>

          <div className="space-y-1.5">
            <Label htmlFor="reason">Reason</Label>
            <Input
              id="reason"
              placeholder="Reason for refund (optional)"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
            />
          </div>

          <div className="flex items-center justify-end gap-2 pt-1">
            <Button type="button" variant="outline" size="sm" onClick={onClose}>
              Cancel
            </Button>
            <Button
              type="submit"
              size="sm"
              disabled={submitting}
              className="bg-red-600 hover:bg-red-700 text-white border-0"
            >
              {submitting ? 'Processing…' : 'Confirm Refund'}
            </Button>
          </div>
        </form>
      </div>
    </div>
  )
}
