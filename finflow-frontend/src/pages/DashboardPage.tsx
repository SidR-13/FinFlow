import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { TrendingUp, CheckCircle, XCircle, ShieldAlert, RefreshCw } from 'lucide-react'
import { cn } from '@/lib/utils'
import { formatCurrency, formatDateShort, truncateId } from '@/lib/formatters'
import { getMetrics, listPayments, type MetricsOverview, type Payment } from '@/lib/api'
import { PaymentStatusBadge } from '@/components/ui/badge'

export function DashboardPage() {
  const navigate = useNavigate()
  const [metrics, setMetrics] = useState<MetricsOverview | null>(null)
  const [payments, setPayments] = useState<Payment[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  async function load() {
    setLoading(true)
    setError(null)
    try {
      const [m, p] = await Promise.all([getMetrics(), listPayments(0, 10)])
      setMetrics(m)
      setPayments(p.content)
    } catch {
      setError('Failed to load dashboard data.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => { document.title = 'Dashboard — FinFlow' }, [])
  useEffect(() => { load() }, [])

  return (
    <div>
      <div className="page-header flex items-start justify-between">
        <div>
          <h1 className="page-title">Dashboard</h1>
          <p className="page-subtitle">Revenue overview and recent payment activity</p>
        </div>
        <button
          onClick={load}
          className="mt-0.5 p-1.5 rounded-md text-slate-400 hover:text-slate-600 hover:bg-slate-100 transition-colors"
          title="Refresh"
        >
          <RefreshCw size={15} className={loading ? 'animate-spin' : ''} />
        </button>
      </div>

      <div className="p-8 space-y-8">
        {error && (
          <div className="rounded-md bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm">
            {error}
          </div>
        )}

        {/* Metric cards */}
        <div className="grid grid-cols-4 gap-4">
          <MetricCard
            label="Total Volume"
            value={metrics ? formatCurrency(metrics.totalVolumeCents) : '—'}
            icon={TrendingUp}
            iconBg="bg-indigo-50"
            iconColor="text-indigo-600"
            borderColor="#6366f1"
            loading={loading}
          />
          <MetricCard
            label="Successful"
            value={metrics ? metrics.successfulPayments.toLocaleString() : '—'}
            icon={CheckCircle}
            iconBg="bg-green-50"
            iconColor="text-green-600"
            borderColor="#16a34a"
            loading={loading}
            onClick={() => navigate('/payments?status=SUCCEEDED')}
          />
          <MetricCard
            label="Failed"
            value={metrics ? metrics.failedPayments.toLocaleString() : '—'}
            icon={XCircle}
            iconBg="bg-red-50"
            iconColor="text-red-600"
            borderColor="#dc2626"
            loading={loading}
            onClick={() => navigate('/payments?status=FAILED')}
          />
          <MetricCard
            label="Fraud Alerts"
            value={metrics ? metrics.fraudAlerts.toLocaleString() : '—'}
            icon={ShieldAlert}
            iconBg="bg-amber-50"
            iconColor="text-amber-600"
            borderColor="#d97706"
            loading={loading}
          />
        </div>

        {/* Recent payments table */}
        <div className="bg-white rounded-lg border border-border shadow-sm overflow-hidden">
          <div className="px-5 py-4 border-b border-border flex items-center justify-between">
            <h2 className="text-sm font-semibold text-slate-900">Recent Payments</h2>
            <Link
              to="/payments"
              className="text-xs text-indigo-600 hover:text-indigo-700 font-medium"
            >
              View all
            </Link>
          </div>

          {loading ? (
            <div className="divide-y divide-border">
              {Array.from({ length: 5 }).map((_, i) => (
                <div key={i} className="px-5 py-3.5 flex items-center gap-4 animate-pulse">
                  <div className="h-3.5 bg-slate-100 rounded w-20" />
                  <div className="h-3.5 bg-slate-100 rounded w-16 ml-auto" />
                  <div className="h-5 bg-slate-100 rounded w-16" />
                  <div className="h-3.5 bg-slate-100 rounded w-20" />
                </div>
              ))}
            </div>
          ) : payments.length === 0 ? (
            <p className="px-5 py-10 text-center text-sm text-slate-400">No payments yet.</p>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-500 uppercase tracking-wider bg-slate-50/50">
                  <th className="px-5 py-2.5 text-left font-medium">ID</th>
                  <th className="px-5 py-2.5 text-right font-medium">Amount</th>
                  <th className="px-5 py-2.5 text-left font-medium">Currency</th>
                  <th className="px-5 py-2.5 text-left font-medium">Status</th>
                  <th className="px-5 py-2.5 text-left font-medium">Date</th>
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
                    <td className="px-5 py-3 text-slate-500 text-xs">{formatDateShort(p.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>
    </div>
  )
}

interface MetricCardProps {
  label: string
  value: string
  icon: React.ElementType
  iconBg: string
  iconColor: string
  borderColor: string
  loading: boolean
  onClick?: () => void
}

function MetricCard({ label, value, icon: Icon, iconBg, iconColor, borderColor, loading, onClick }: MetricCardProps) {
  return (
    <div
      onClick={onClick}
      style={{ borderLeft: `3px solid ${borderColor}` }}
      className={cn(
        'bg-white rounded-lg border border-border p-5 shadow-sm transition-all',
        onClick ? 'cursor-pointer hover:shadow-md hover:bg-slate-50/70' : '',
      )}
    >
      <div className="flex items-start justify-between mb-3">
        <p className="metric-label">{label}</p>
        <div className={`p-1.5 rounded-md ${iconBg}`}>
          <Icon size={15} className={iconColor} />
        </div>
      </div>
      {loading ? (
        <div className="h-8 bg-slate-100 rounded animate-pulse w-24" />
      ) : (
        <p className="metric-value">{value}</p>
      )}
    </div>
  )
}
