import { useEffect, useState, useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import { ChevronLeft, ChevronRight, ShieldCheck } from 'lucide-react'
import { formatCurrency, formatDate, truncateId } from '@/lib/formatters'
import { listFraudAlerts, type Payment } from '@/lib/api'
import { PaymentStatusBadge } from '@/components/ui/badge'

function ScoreRing({ score }: { score: number }) {
  const color = score >= 80 ? '#ef4444' : score >= 50 ? '#f59e0b' : '#10b981'

  const radius = 14
  const circumference = 2 * Math.PI * radius
  const offset = circumference - (score / 100) * circumference

  return (
    <div className="relative w-10 h-10 flex-shrink-0">
      <svg className="w-10 h-10 -rotate-90" viewBox="0 0 40 40">
        <circle cx="20" cy="20" r={radius} fill="none" stroke="#f1f5f9" strokeWidth="5" />
        <circle
          cx="20"
          cy="20"
          r={radius}
          fill="none"
          stroke={color}
          strokeWidth="5"
          strokeDasharray={circumference}
          strokeDashoffset={offset}
          strokeLinecap="round"
        />
      </svg>
      <div className="absolute inset-0 flex items-center justify-center">
        <span className="text-[10px] font-bold tabular leading-none" style={{ color }}>
          {score}
        </span>
      </div>
    </div>
  )
}

function FlagTag({ flag }: { flag: string }) {
  return (
    <span className="inline-flex items-center px-1.5 py-0.5 rounded text-[10px] font-semibold bg-amber-50 text-amber-700 border border-amber-200">
      {flag}
    </span>
  )
}

/** Payments whose fraud score is at or above a chosen threshold. */
export function FraudPage() {
  const navigate = useNavigate()
  const [alerts, setAlerts] = useState<Payment[]>([])
  const [totalPages, setTotalPages] = useState(0)
  const [totalElements, setTotalElements] = useState(0)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const result = await listFraudAlerts(page, 20)
      setAlerts(result.content)
      setTotalPages(result.totalPages)
      setTotalElements(result.totalElements)
    } catch {
      setError('Failed to load fraud alerts.')
    } finally {
      setLoading(false)
    }
  }, [page])

  useEffect(() => {
    document.title = 'Fraud Alerts — FinFlow'
  }, [])
  useEffect(() => {
    load()
  }, [load])

  return (
    <div className="page-enter">
      <div className="page-header">
        <h1 className="page-title">Fraud Alerts</h1>
        <p className="page-subtitle">Flagged transactions sorted by risk score</p>
      </div>

      <div className="p-8 space-y-5">
        {error && (
          <div className="rounded-lg bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm">
            {error}
          </div>
        )}

        <div className="bg-white rounded-xl border border-border shadow-sm overflow-hidden">
          {loading ? (
            <div className="divide-y divide-border">
              {Array.from({ length: 8 }).map((_, i) => (
                <div key={i} className="px-6 py-4 flex items-center gap-4 animate-pulse">
                  <div className="w-10 h-10 bg-slate-100 rounded-full flex-shrink-0" />
                  <div className="h-3 bg-slate-100 rounded w-20" />
                  <div className="h-3 bg-slate-100 rounded w-24" />
                  <div className="h-5 bg-slate-100 rounded-full w-16" />
                  <div className="h-3 bg-slate-100 rounded w-32 ml-auto" />
                </div>
              ))}
            </div>
          ) : alerts.length === 0 ? (
            <div className="py-16 flex flex-col items-center gap-2 text-slate-400">
              <ShieldCheck size={32} className="text-emerald-300" />
              <p className="text-sm font-medium text-slate-400">All clear — no fraud alerts.</p>
              <p className="text-xs text-slate-300">
                All transactions are within acceptable risk thresholds.
              </p>
            </div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-400 uppercase tracking-widest bg-slate-50/60">
                  <th className="px-6 py-3 text-left font-semibold">Risk</th>
                  <th className="px-6 py-3 text-left font-semibold">Payment ID</th>
                  <th className="px-6 py-3 text-right font-semibold">Amount</th>
                  <th className="px-6 py-3 text-left font-semibold">Status</th>
                  <th className="px-6 py-3 text-left font-semibold">Flags</th>
                  <th className="px-6 py-3 text-left font-semibold">Date</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {alerts.map((p) => (
                  <tr
                    key={p.id}
                    onClick={() => navigate(`/payments/${p.id}`)}
                    className="hover:bg-slate-50 cursor-pointer transition-colors"
                    style={p.fraudScore >= 80 ? { borderLeft: '3px solid #ef4444' } : undefined}
                  >
                    <td className="px-6 py-3.5">
                      <ScoreRing score={p.fraudScore} />
                    </td>
                    <td className="px-6 py-3.5 tabular text-slate-500 text-xs">
                      {truncateId(p.id)}
                    </td>
                    <td className="px-6 py-3.5 text-right font-semibold text-slate-900 tabular">
                      {formatCurrency(p.amount, p.currency)}
                    </td>
                    <td className="px-6 py-3.5">
                      <PaymentStatusBadge status={p.status} />
                    </td>
                    <td className="px-6 py-3.5">
                      {p.fraudFlags.length > 0 ? (
                        <div className="flex flex-wrap gap-1">
                          {p.fraudFlags.map((flag) => (
                            <FlagTag key={flag} flag={flag} />
                          ))}
                        </div>
                      ) : (
                        <span className="text-slate-300 text-xs">—</span>
                      )}
                    </td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">
                      {formatDate(p.createdAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}

          {!loading && totalPages > 1 && (
            <div className="px-6 py-3 border-t border-border flex items-center justify-between text-xs text-slate-500">
              <span>
                {totalElements.toLocaleString()} total · page {page + 1} of {totalPages}
              </span>
              <div className="flex items-center gap-1">
                <button
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                  disabled={page === 0}
                  className="p-1.5 rounded-md hover:bg-slate-100 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
                >
                  <ChevronLeft size={14} />
                </button>
                <button
                  onClick={() => setPage((p) => Math.min(totalPages - 1, p + 1))}
                  disabled={page >= totalPages - 1}
                  className="p-1.5 rounded-md hover:bg-slate-100 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
                >
                  <ChevronRight size={14} />
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  )
}
