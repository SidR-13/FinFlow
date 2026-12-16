import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { TrendingUp, CheckCircle, XCircle, ShieldAlert, RefreshCw, ArrowRight } from 'lucide-react'
import {
  AreaChart,
  Area,
  XAxis,
  YAxis,
  Tooltip,
  ResponsiveContainer,
} from 'recharts'
import { cn } from '@/lib/utils'
import { formatCurrency, formatDateShort, truncateId } from '@/lib/formatters'
import { getMetrics, listPayments, listFraudAlerts, API_BASE, type MetricsOverview, type Payment } from '@/lib/api'
import { useAuthStore } from '@/store/authStore'
import { PaymentStatusBadge } from '@/components/ui/badge'

export function DashboardPage() {
  const navigate = useNavigate()
  const [metrics, setMetrics] = useState<MetricsOverview | null>(null)
  const [payments, setPayments] = useState<Payment[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [topFraud, setTopFraud] = useState<Payment[]>([])

  async function load() {
    setLoading(true)
    setError(null)
    try {
      const [m, p] = await Promise.all([getMetrics(), listPayments(0, 5)])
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

  // Fraud alerts — independent fetch, silent on failure
  useEffect(() => {
    async function loadFraud() {
      try {
        const result = await listFraudAlerts(0, 3, 50)
        setTopFraud(result.content)
      } catch { /* silent */ }
    }
    loadFraud()
  }, [])

  useEffect(() => {
    const token = useAuthStore.getState().token
    if (!token) return
    const ctrl = new AbortController()
    fetch(`${API_BASE}/api/v1/metrics/stream`, {
      headers: { Authorization: `Bearer ${token}` },
      signal: ctrl.signal,
    }).then(async (res) => {
      if (!res.ok || !res.body) return
      const reader = res.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      while (true) {
        const { done, value } = await reader.read()
        if (done) break
        buffer += decoder.decode(value, { stream: true })
        const lines = buffer.split('\n')
        buffer = lines.pop() ?? ''
        for (const line of lines) {
          if (line.startsWith('data:')) {
            try {
              const m = JSON.parse(line.slice(5).trim()) as MetricsOverview
              setMetrics(m)
            } catch { /* ignore */ }
          }
        }
      }
    }).catch(() => { /* ignore abort */ })
    return () => ctrl.abort()
  }, [])

  return (
    <div className="page-enter">
      <div className="page-header flex items-start justify-between">
        <div>
          <h1 className="page-title">Dashboard</h1>
          <p className="page-subtitle">Revenue overview and recent payment activity</p>
        </div>
        <button
          onClick={load}
          className="mt-1 p-1.5 rounded-md text-slate-400 hover:text-slate-600 hover:bg-slate-100 transition-colors"
          title="Refresh"
        >
          <RefreshCw size={15} className={loading ? 'animate-spin' : ''} />
        </button>
      </div>

      <div className="p-8 space-y-8">
        {error && (
          <div className="rounded-lg bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm flex items-center gap-2">
            <XCircle size={15} className="flex-shrink-0" />
            {error}
          </div>
        )}

        {/* Metric cards */}
        <div className="grid grid-cols-4 gap-5">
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
            iconBg="bg-emerald-50"
            iconColor="text-emerald-600"
            borderColor="#10b981"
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
            onClick={() => navigate('/fraud')}
          />
        </div>

        {/* Quick stats row */}
        {metrics && !loading && (
          <QuickStatsRow metrics={metrics} />
        )}

        {/* Revenue chart + Transaction breakdown */}
        <div className="grid grid-cols-5 gap-5">
          <div className="col-span-3 bg-white rounded-xl border border-border shadow-sm p-5">
            <h2 className="text-sm font-semibold text-slate-900 mb-4">Payment Volume</h2>
            <RevenueChart payments={payments} />
          </div>
          <div className="col-span-2 bg-white rounded-xl border border-border shadow-sm p-5">
            <h2 className="text-sm font-semibold text-slate-900 mb-4">Transaction Breakdown</h2>
            {metrics ? (
              <TransactionBreakdown metrics={metrics} />
            ) : (
              <div className="h-[200px] flex items-center justify-center text-slate-300 text-sm">
                No data
              </div>
            )}
          </div>
        </div>

        {/* Top fraud alerts */}
        {topFraud.length > 0 && (
          <FraudAlertsSummary alerts={topFraud} />
        )}

        {/* Recent payments table */}
        <div className="bg-white rounded-xl border border-border shadow-sm overflow-hidden">
          <div className="px-6 py-4 border-b border-border flex items-center justify-between">
            <h2 className="text-sm font-semibold text-slate-900">Recent Payments</h2>
            <Link
              to="/payments"
              className="flex items-center gap-1 text-xs text-indigo-600 hover:text-indigo-700 font-semibold transition-colors"
            >
              View all
              <ArrowRight size={11} />
            </Link>
          </div>

          {loading ? (
            <div className="divide-y divide-border">
              {Array.from({ length: 5 }).map((_, i) => (
                <div key={i} className="px-6 py-4 flex items-center gap-4 animate-pulse">
                  <div className="h-3 bg-slate-100 rounded w-20" />
                  <div className="h-3 bg-slate-100 rounded w-16 ml-auto" />
                  <div className="h-5 bg-slate-100 rounded-full w-16" />
                  <div className="h-3 bg-slate-100 rounded w-20" />
                </div>
              ))}
            </div>
          ) : payments.length === 0 ? (
            <div className="py-14 flex flex-col items-center gap-2 text-slate-400">
              <TrendingUp size={28} className="text-slate-200" />
              <p className="text-sm">No payments yet.</p>
            </div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-400 uppercase tracking-widest bg-slate-50/60">
                  <th className="px-6 py-3 text-left font-semibold">ID</th>
                  <th className="px-6 py-3 text-right font-semibold">Amount</th>
                  <th className="px-6 py-3 text-left font-semibold">Currency</th>
                  <th className="px-6 py-3 text-left font-semibold">Status</th>
                  <th className="px-6 py-3 text-left font-semibold">Date</th>
                </tr>
              </thead>
              <tbody>
                {payments.map((p, i) => (
                  <tr
                    key={p.id}
                    onClick={() => navigate(`/payments/${p.id}`)}
                    className={cn(
                      'border-b border-border last:border-0 hover:bg-indigo-50/40 cursor-pointer transition-colors',
                      i % 2 === 1 ? 'bg-slate-50/40' : '',
                    )}
                  >
                    <td className="px-6 py-3.5 tabular text-slate-500 text-xs">{truncateId(p.id)}</td>
                    <td className="px-6 py-3.5 text-right font-semibold text-slate-900 tabular">
                      {formatCurrency(p.amount, p.currency)}
                    </td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">{p.currency}</td>
                    <td className="px-6 py-3.5">
                      <PaymentStatusBadge status={p.status} />
                    </td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">{formatDateShort(p.createdAt)}</td>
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

// ── Quick Stats Row ────────────────────────────────────────────────────────────

function QuickStatsRow({ metrics }: { metrics: MetricsOverview }) {
  // Total volume is before refunds, so it averages over every payment that took money.
  const charged = metrics.successfulPayments + metrics.refundedPayments
  const avgValue = charged > 0 ? metrics.totalVolumeCents / charged : 0

  const fraudRate =
    metrics.totalPayments > 0
      ? ((metrics.fraudAlerts / metrics.totalPayments) * 100).toFixed(1)
      : '0.0'

  const successRate = Math.min(
    metrics.totalPayments > 0
      ? (metrics.successfulPayments / metrics.totalPayments) * 100
      : 0,
    100,
  ).toFixed(1)

  const stats = [
    { label: 'Avg. Payment Value', value: formatCurrency(avgValue) },
    { label: 'Fraud Rate', value: `${fraudRate}%` },
    { label: 'Success Rate', value: `${successRate}%` },
    { label: 'Refunded', value: formatCurrency(metrics.refundedCents) },
  ]

  return (
    <div className="grid grid-cols-4 gap-5">
      {stats.map(({ label, value }) => (
        <div
          key={label}
          className="bg-white rounded-xl border border-border shadow-sm px-5 py-4 flex items-center justify-between"
        >
          <span className="text-xs text-slate-400 font-medium">{label}</span>
          <span className="text-sm font-bold text-slate-800 tabular">{value}</span>
        </div>
      ))}
    </div>
  )
}

// ── Revenue Chart ──────────────────────────────────────────────────────────────

interface ChartPoint {
  date: string
  amount: number
}

function RevenueChart({ payments }: { payments: Payment[] }) {
  const data: ChartPoint[] = (() => {
    try {
      const byDate = new Map<string, number>()
      for (const p of payments) {
        if (p.status !== 'SUCCEEDED') continue
        const date = p.createdAt.slice(0, 10)
        byDate.set(date, (byDate.get(date) ?? 0) + p.amount)
      }
      return Array.from(byDate.entries())
        .sort(([a], [b]) => a.localeCompare(b))
        .map(([date, cents]) => ({
          date: new Date(date).toLocaleDateString('en-US', { month: 'short', day: 'numeric' }),
          amount: Math.round(cents / 100),
        }))
    } catch {
      return []
    }
  })()

  if (data.length === 0) {
    return (
      <div className="h-[200px] flex items-center justify-center text-slate-300 text-sm">
        No completed payments to chart
      </div>
    )
  }

  return (
    <ResponsiveContainer width="100%" height={200}>
      <AreaChart data={data} margin={{ top: 4, right: 4, left: -10, bottom: 0 }}>
        <defs>
          <linearGradient id="indigoGrad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="5%" stopColor="#6366f1" stopOpacity={0.2} />
            <stop offset="95%" stopColor="#6366f1" stopOpacity={0} />
          </linearGradient>
        </defs>
        <XAxis
          dataKey="date"
          tick={{ fontSize: 11, fill: '#94a3b8' }}
          axisLine={false}
          tickLine={false}
        />
        <YAxis
          tick={{ fontSize: 11, fill: '#94a3b8' }}
          axisLine={false}
          tickLine={false}
          tickFormatter={(v: number) => `$${v.toLocaleString()}`}
        />
        <Tooltip
          contentStyle={{
            background: '#fff',
            border: '1px solid #e2e8f0',
            borderRadius: '8px',
            fontSize: '12px',
            boxShadow: '0 4px 6px -1px rgb(0 0 0 / 0.1)',
          }}
          formatter={(value) => [`$${Number(value ?? 0).toLocaleString()}`, 'Volume']}
          cursor={{ stroke: '#6366f1', strokeWidth: 1, strokeDasharray: '4 2' }}
        />
        <Area
          type="monotone"
          dataKey="amount"
          stroke="#6366f1"
          strokeWidth={2}
          fill="url(#indigoGrad)"
          dot={false}
          activeDot={{ r: 4, fill: '#6366f1', strokeWidth: 0 }}
        />
      </AreaChart>
    </ResponsiveContainer>
  )
}

// ── Transaction Breakdown ──────────────────────────────────────────────────────

function TransactionBreakdown({ metrics }: { metrics: MetricsOverview }) {
  const other = Math.max(0, metrics.totalPayments - metrics.successfulPayments
    - metrics.failedPayments - metrics.refundedPayments)
  const total = metrics.totalPayments || 1

  const rows = [
    {
      label: 'Succeeded',
      count: metrics.successfulPayments,
      pct: (metrics.successfulPayments / total) * 100,
      bar: 'bg-emerald-500',
      text: 'text-emerald-700',
      bg: 'bg-emerald-50',
    },
    {
      label: 'Failed',
      count: metrics.failedPayments,
      pct: (metrics.failedPayments / total) * 100,
      bar: 'bg-red-500',
      text: 'text-red-700',
      bg: 'bg-red-50',
    },
    {
      label: 'Refunded',
      count: metrics.refundedPayments,
      pct: (metrics.refundedPayments / total) * 100,
      bar: 'bg-violet-500',
      text: 'text-violet-700',
      bg: 'bg-violet-50',
    },
    {
      label: 'Pending / Other',
      count: other,
      pct: (other / total) * 100,
      bar: 'bg-slate-300',
      text: 'text-slate-600',
      bg: 'bg-slate-50',
    },
  ]

  return (
    <div className="space-y-4 pt-1">
      {rows.map(({ label, count, pct, bar, text, bg }) => (
        <div key={label} className="space-y-1.5">
          <div className="flex items-center justify-between text-xs">
            <span className="text-slate-600 font-medium">{label}</span>
            <div className="flex items-center gap-2">
              <span className={cn('font-semibold tabular', text)}>{count.toLocaleString()}</span>
              <span className={cn('px-1.5 py-0.5 rounded-full font-semibold tabular text-[10px]', bg, text)}>
                {pct.toFixed(1)}%
              </span>
            </div>
          </div>
          <div className="h-2 bg-slate-100 rounded-full overflow-hidden">
            <div
              className={cn('h-full rounded-full transition-all duration-500', bar)}
              style={{ width: `${Math.max(pct, pct > 0 ? 1 : 0)}%` }}
            />
          </div>
        </div>
      ))}

      <p className="text-xs text-slate-400 pt-2">
        {metrics.totalPayments.toLocaleString()} total transactions
      </p>
    </div>
  )
}

// ── Fraud Alerts Summary ───────────────────────────────────────────────────────

function FraudAlertsSummary({ alerts }: { alerts: Payment[] }) {
  return (
    <div className="bg-white rounded-xl border border-border shadow-sm overflow-hidden">
      <div className="px-6 py-4 border-b border-border flex items-center justify-between">
        <div className="flex items-center gap-2">
          <ShieldAlert size={14} className="text-amber-500" />
          <h2 className="text-sm font-semibold text-slate-900">Recent Fraud Alerts</h2>
        </div>
        <Link
          to="/fraud"
          className="flex items-center gap-1 text-xs text-indigo-600 hover:text-indigo-700 font-semibold transition-colors"
        >
          View all
          <ArrowRight size={11} />
        </Link>
      </div>
      <table className="w-full text-sm">
        <thead>
          <tr className="border-b border-border text-xs text-slate-400 uppercase tracking-widest bg-slate-50/60">
            <th className="px-6 py-3 text-left font-semibold">Payment ID</th>
            <th className="px-6 py-3 text-right font-semibold">Amount</th>
            <th className="px-6 py-3 text-left font-semibold">Date</th>
            <th className="px-6 py-3 text-right font-semibold">Risk Score</th>
          </tr>
        </thead>
        <tbody>
          {alerts.map((p, i) => (
            <tr
              key={p.id}
              className={cn(
                'border-b border-border last:border-0 hover:bg-indigo-50/40 transition-colors',
                i % 2 === 1 ? 'bg-slate-50/40' : '',
              )}
            >
              <td className="px-6 py-3.5 tabular text-slate-500 text-xs">{truncateId(p.id)}</td>
              <td className="px-6 py-3.5 text-right font-semibold text-slate-900 tabular">
                {formatCurrency(p.amount, p.currency)}
              </td>
              <td className="px-6 py-3.5 text-slate-400 text-xs">{formatDateShort(p.createdAt)}</td>
              <td className="px-6 py-3.5 text-right">
                <FraudScoreChip score={p.fraudScore} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function FraudScoreChip({ score }: { score: number }) {
  const color =
    score >= 80
      ? 'bg-red-100 text-red-700'
      : score >= 60
        ? 'bg-amber-100 text-amber-700'
        : 'bg-yellow-50 text-yellow-700'

  return (
    <span className={cn('inline-block px-2 py-0.5 rounded-full text-xs font-bold tabular', color)}>
      {score}
    </span>
  )
}

// ── Metric Card ────────────────────────────────────────────────────────────────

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
        'bg-white rounded-xl border border-border p-6 shadow-sm transition-all duration-200',
        onClick ? 'cursor-pointer hover:shadow-md hover:-translate-y-0.5' : '',
      )}
    >
      <div className="flex items-start justify-between mb-4">
        <p className="metric-label">{label}</p>
        <div className={`p-2 rounded-lg ${iconBg}`}>
          <Icon size={16} className={iconColor} />
        </div>
      </div>
      {loading ? (
        <div className="h-10 bg-slate-100 rounded-lg animate-pulse w-28" />
      ) : (
        <p className="metric-value">{value}</p>
      )}
    </div>
  )
}
