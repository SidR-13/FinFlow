import { useEffect, useState, useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import { ChevronLeft, ChevronRight, BookOpen } from 'lucide-react'
import { formatCurrency, formatDate, truncateId } from '@/lib/formatters'
import { listLedger, getLedgerBalance, type LedgerEntry } from '@/lib/api'

/** The merchant's ledger entries, newest first, with the balance. */
export function LedgerPage() {
  const navigate = useNavigate()
  const [entries, setEntries] = useState<LedgerEntry[]>([])
  const [balance, setBalance] = useState<{ balanceCents: number; currency: string } | null>(null)
  const [totalPages, setTotalPages] = useState(0)
  const [totalElements, setTotalElements] = useState(0)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const [result, bal] = await Promise.all([listLedger(page, 20), getLedgerBalance()])
      setEntries(result.content)
      setTotalPages(result.totalPages)
      setTotalElements(result.totalElements)
      setBalance(bal)
    } catch {
      setError('Failed to load ledger.')
    } finally {
      setLoading(false)
    }
  }, [page])

  useEffect(() => {
    document.title = 'Ledger — FinFlow'
  }, [])
  useEffect(() => {
    load()
  }, [load])

  return (
    <div className="page-enter">
      <div className="page-header flex items-start justify-between">
        <div>
          <h1 className="page-title">Ledger</h1>
          <p className="page-subtitle">Double-entry ledger entries and running balance</p>
        </div>
        {loading ? (
          <div className="mt-1 h-10 w-36 bg-slate-100 rounded-lg animate-pulse" />
        ) : (
          balance && (
            <div className="mt-1 text-right">
              <p className="text-[10px] font-semibold text-slate-400 uppercase tracking-widest mb-1">
                Net Balance
              </p>
              <p
                className={`text-3xl font-bold tabular tracking-tight ${balance.balanceCents >= 0 ? 'text-emerald-600' : 'text-red-600'}`}
              >
                {formatCurrency(balance.balanceCents, balance.currency)}
              </p>
            </div>
          )
        )}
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
                  <div className="h-3 bg-slate-100 rounded w-24" />
                  <div className="h-3 bg-slate-100 rounded w-28" />
                  <div className="h-5 bg-slate-100 rounded-full w-14" />
                  <div className="h-3 bg-slate-100 rounded w-20 ml-auto" />
                </div>
              ))}
            </div>
          ) : entries.length === 0 ? (
            <div className="py-16 flex flex-col items-center gap-2 text-slate-400">
              <BookOpen size={32} className="text-slate-200" />
              <p className="text-sm font-medium">No ledger entries yet.</p>
            </div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-400 uppercase tracking-widest bg-slate-50/60">
                  <th className="px-6 py-3 text-left font-semibold">Payment ID</th>
                  <th className="px-6 py-3 text-left font-semibold">Account</th>
                  <th className="px-6 py-3 text-left font-semibold">Type</th>
                  <th className="px-6 py-3 text-right font-semibold">Amount</th>
                  <th className="px-6 py-3 text-left font-semibold">Currency</th>
                  <th className="px-6 py-3 text-left font-semibold">Date</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {entries.map((e) => (
                  <tr
                    key={e.id}
                    onClick={() => navigate(`/payments/${e.paymentId}`)}
                    className={`cursor-pointer transition-colors hover:brightness-95 ${
                      e.entryType === 'CREDIT' ? 'bg-emerald-50/40' : 'bg-red-50/30'
                    }`}
                  >
                    <td className="px-6 py-3.5 tabular text-slate-500 text-xs">
                      {truncateId(e.paymentId)}
                    </td>
                    <td className="px-6 py-3.5 text-slate-700 text-sm font-medium">
                      {e.accountType.replace(/_/g, ' ')}
                    </td>
                    <td className="px-6 py-3.5">
                      <span
                        className={`text-xs font-semibold px-2 py-0.5 rounded-full border ${
                          e.entryType === 'CREDIT'
                            ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                            : 'bg-red-50 text-red-700 border-red-200'
                        }`}
                      >
                        {e.entryType}
                      </span>
                    </td>
                    <td className="px-6 py-3.5 text-right font-semibold text-slate-900 tabular">
                      {formatCurrency(e.amount, e.currency)}
                    </td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">{e.currency}</td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">
                      {formatDate(e.createdAt)}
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
