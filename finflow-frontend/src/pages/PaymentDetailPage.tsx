import { useCallback, useEffect, useState } from 'react'
import { useParams, useNavigate } from 'react-router-dom'
import { ArrowLeft, AlertTriangle, CheckCircle2, XCircle, RefreshCw, Banknote } from 'lucide-react'
import { formatCurrency, formatDate } from '@/lib/formatters'
import {
  getPayment,
  getLedgerForPayment,
  refundPayment,
  type Payment,
  type PaymentStatus,
  type LedgerEntry,
} from '@/lib/api'
import { PaymentStatusBadge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

/** One payment: its fraud analysis, its ledger entries, and a form to refund part or all of it. */
export function PaymentDetailPage() {
  const { id } = useParams<{ id: string }>()
  const navigate = useNavigate()
  const [payment, setPayment] = useState<Payment | null>(null)
  const [ledger, setLedger] = useState<LedgerEntry[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [showRefundModal, setShowRefundModal] = useState(false)

  // Also run after a refund, which changes the status, the refundable amount and the ledger.
  const load = useCallback(async () => {
    const [p, l] = await Promise.all([getPayment(id!), getLedgerForPayment(id!)])
    setPayment(p)
    setLedger(l)
    document.title = `Payment ${p.id.slice(0, 8)} — FinFlow`
  }, [id])

  useEffect(() => {
    if (!id) return
    setLoading(true)
    load()
      .catch(() => setError('Payment not found.'))
      .finally(() => setLoading(false))
  }, [id, load])

  if (loading) {
    return (
      <div>
        <div className="page-header">
          <div className="h-5 bg-slate-100 rounded animate-pulse w-40" />
        </div>
        <div className="p-8 space-y-4">
          {Array.from({ length: 3 }).map((_, i) => (
            <div key={i} className="h-36 bg-slate-100 rounded-xl animate-pulse" />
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
          <div className="rounded-xl bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm flex items-center gap-2">
            <XCircle size={15} className="flex-shrink-0" />
            {error ?? 'This payment does not exist or you do not have access.'}
          </div>
          <button
            onClick={() => navigate('/payments')}
            className="mt-4 text-sm text-indigo-600 hover:text-indigo-700 font-medium"
          >
            Back to payments
          </button>
        </div>
      </div>
    )
  }

  const canRefund = (payment.refundableAmount ?? 0) > 0

  return (
    <div className="page-enter">
      <div className="page-header flex items-start justify-between">
        <div>
          <button
            onClick={() => navigate('/payments')}
            className="flex items-center gap-1 text-xs text-slate-400 hover:text-slate-600 mb-2.5 transition-colors font-medium"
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
            className="mt-7 text-red-600 border-red-200 hover:bg-red-50 hover:border-red-300"
            onClick={() => setShowRefundModal(true)}
          >
            Issue Refund
          </Button>
        )}
      </div>

      <div className="p-8 space-y-5">
        {/* Hero amount card */}
        <div className="bg-white rounded-xl border border-border shadow-sm p-6 flex items-center justify-between">
          <div>
            <p className="text-xs font-semibold text-slate-400 uppercase tracking-widest mb-2">
              Payment Amount
            </p>
            <p className="text-5xl font-bold text-slate-900 tabular tracking-tight">
              {formatCurrency(payment.amount, payment.currency)}
            </p>
            <div className="flex items-center gap-3 mt-3">
              <PaymentStatusBadge status={payment.status} />
              <span className="text-xs text-slate-400">{formatDate(payment.createdAt)}</span>
            </div>
          </div>
          <StatusTimeline status={payment.status} />
        </div>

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
          <div className="flex items-start gap-6">
            <FraudGauge score={payment.fraudScore} />
            <div className="flex-1">
              <p className="text-sm font-semibold text-slate-700 mb-1">
                {payment.fraudScore >= 80
                  ? 'High Risk — Manual review recommended'
                  : payment.fraudScore >= 50
                    ? 'Medium Risk — Monitor closely'
                    : 'Low Risk — No action needed'}
              </p>
              <p className="text-xs text-slate-400 mb-4">Fraud score: {payment.fraudScore}/100</p>
              {payment.fraudFlags.length > 0 ? (
                <ul className="space-y-2">
                  {payment.fraudFlags.map((flag) => (
                    <li key={flag} className="flex items-center gap-2 text-xs text-slate-600">
                      <AlertTriangle size={11} className="text-amber-500 flex-shrink-0" />
                      {flag}
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="text-xs text-slate-400 flex items-center gap-1.5">
                  <CheckCircle2 size={12} className="text-emerald-500" />
                  No fraud flags detected.
                </p>
              )}
            </div>
          </div>
        </Section>

        {/* Ledger entries */}
        <Section title="Ledger Entries">
          {ledger.length === 0 ? (
            <div className="py-8 flex flex-col items-center gap-2 text-slate-400">
              <Banknote size={24} className="text-slate-200" />
              <p className="text-sm">No ledger entries.</p>
            </div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-400 uppercase tracking-widest">
                  <th className="pb-3 text-left font-semibold">Account</th>
                  <th className="pb-3 text-left font-semibold">Entry Type</th>
                  <th className="pb-3 text-right font-semibold">Amount</th>
                  <th className="pb-3 text-left font-semibold">Description</th>
                  <th className="pb-3 text-left font-semibold">Date</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {ledger.map((entry) => (
                  <tr
                    key={entry.id}
                    className={entry.entryType === 'CREDIT' ? 'bg-emerald-50/50' : 'bg-red-50/30'}
                  >
                    <td className="py-3 pr-4 text-slate-700 text-sm font-medium">
                      {entry.accountType.replace(/_/g, ' ')}
                    </td>
                    <td className="py-3 pr-4">
                      <span
                        className={`text-xs font-semibold px-2 py-0.5 rounded-full border ${
                          entry.entryType === 'CREDIT'
                            ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                            : 'bg-red-50 text-red-700 border-red-200'
                        }`}
                      >
                        {entry.entryType}
                      </span>
                    </td>
                    <td className="py-3 pr-4 text-right tabular font-semibold text-slate-900">
                      {formatCurrency(entry.amount, entry.currency)}
                    </td>
                    <td className="py-3 pr-4 text-slate-500 text-xs">{entry.description ?? '—'}</td>
                    <td className="py-3 text-slate-400 text-xs">{formatDate(entry.createdAt)}</td>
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
            load().catch(() => setError('Refunded, but the page could not be reloaded.'))
          }}
        />
      )}
    </div>
  )
}

function FraudGauge({ score }: { score: number }) {
  const color =
    score >= 80
      ? { bg: 'bg-red-500', ring: '#ef4444', label: 'High' }
      : score >= 50
        ? { bg: 'bg-amber-500', ring: '#f59e0b', label: 'Med' }
        : { bg: 'bg-emerald-500', ring: '#10b981', label: 'Low' }

  const radius = 30
  const circumference = 2 * Math.PI * radius
  const offset = circumference - (score / 100) * circumference

  return (
    <div className="flex-shrink-0 flex flex-col items-center gap-1">
      <div className="relative w-20 h-20">
        <svg className="w-20 h-20 -rotate-90" viewBox="0 0 80 80">
          <circle cx="40" cy="40" r={radius} fill="none" stroke="#f1f5f9" strokeWidth="8" />
          <circle
            cx="40"
            cy="40"
            r={radius}
            fill="none"
            stroke={color.ring}
            strokeWidth="8"
            strokeDasharray={circumference}
            strokeDashoffset={offset}
            strokeLinecap="round"
            style={{ transition: 'stroke-dashoffset 0.5s ease' }}
          />
        </svg>
        <div className="absolute inset-0 flex flex-col items-center justify-center">
          <span className="text-xl font-bold text-slate-900 tabular leading-none">{score}</span>
          <span className="text-[9px] font-semibold text-slate-400 uppercase tracking-wide mt-0.5">
            {color.label}
          </span>
        </div>
      </div>
    </div>
  )
}

const STATUS_STEPS: { status: PaymentStatus[]; label: string }[] = [
  {
    status: ['PENDING', 'PROCESSING', 'SUCCEEDED', 'FAILED', 'REFUNDED', 'PARTIALLY_REFUNDED'],
    label: 'Initiated',
  },
  {
    status: ['PROCESSING', 'SUCCEEDED', 'FAILED', 'REFUNDED', 'PARTIALLY_REFUNDED'],
    label: 'Processing',
  },
  { status: ['SUCCEEDED', 'REFUNDED', 'PARTIALLY_REFUNDED'], label: 'Succeeded' },
]

function StatusTimeline({ status }: { status: PaymentStatus }) {
  const isFailed = status === 'FAILED'

  return (
    <div className="flex items-center gap-0 flex-shrink-0">
      {STATUS_STEPS.map((step, i) => {
        const active = step.status.includes(status)
        const isLast = i === STATUS_STEPS.length - 1
        const dotColor =
          isFailed && i === 2
            ? 'bg-red-200 border-red-200'
            : active
              ? 'bg-indigo-600 border-indigo-600'
              : 'bg-white border-slate-300'
        const lineColor =
          isFailed && i >= 1 ? 'bg-red-200' : active && !isLast ? 'bg-indigo-600' : 'bg-slate-200'

        return (
          <div key={i} className="flex items-center">
            <div className="flex flex-col items-center gap-1">
              <div className={`w-3 h-3 rounded-full border-2 transition-colors ${dotColor}`} />
              <span
                className={`text-[9px] font-semibold whitespace-nowrap ${active && !isFailed ? 'text-indigo-600' : 'text-slate-400'}`}
              >
                {isFailed && i === 2 ? 'Failed' : step.label}
              </span>
            </div>
            {!isLast && <div className={`w-12 h-0.5 -mt-3.5 ${lineColor} transition-colors`} />}
          </div>
        )
      })}
    </div>
  )
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div className="bg-white rounded-xl border border-border shadow-sm p-6">
      <h2 className="text-sm font-bold text-slate-900 mb-4">{title}</h2>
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
      <dt className="text-xs font-semibold text-slate-400 uppercase tracking-widest mb-1.5">
        {label}
      </dt>
      <dd className={`text-sm text-slate-900 ${mono ? 'tabular font-medium' : ''}`}>{value}</dd>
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
  const refundable = payment.refundableAmount ?? 0
  const maxDollars = refundable / 100
  const [amountStr, setAmountStr] = useState(maxDollars.toFixed(2))
  const [reason, setReason] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const dollars = parseFloat(amountStr)
    if (isNaN(dollars) || dollars <= 0 || dollars > maxDollars) {
      setError(`Amount must be between $0.01 and ${formatCurrency(refundable, payment.currency)}.`)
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
      <div className="absolute inset-0 bg-black/40 backdrop-blur-sm" onClick={onClose} />
      <div className="relative bg-white rounded-xl shadow-2xl border border-border w-full max-w-md p-6">
        <h2 className="text-base font-bold text-slate-900 mb-1">Issue Refund</h2>
        <p className="text-xs text-slate-500 mb-5">
          Maximum refundable: {formatCurrency(refundable, payment.currency)}
        </p>

        {error && (
          <div className="mb-4 rounded-lg bg-red-50 border border-red-200 text-red-700 px-3 py-2 text-xs">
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
              {submitting ? (
                <span className="flex items-center gap-1.5">
                  <RefreshCw size={12} className="animate-spin" /> Processing…
                </span>
              ) : (
                'Confirm Refund'
              )}
            </Button>
          </div>
        </form>
      </div>
    </div>
  )
}
