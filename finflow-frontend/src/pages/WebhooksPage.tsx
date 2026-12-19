import { useEffect, useState, useCallback } from 'react'
import { ChevronLeft, ChevronRight, RotateCw, Webhook } from 'lucide-react'
import { formatDate, truncateId } from '@/lib/formatters'
import { listWebhookEvents, retryWebhookEvent, configWebhook, type WebhookEvent } from '@/lib/api'
import { WebhookStatusBadge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'

/** Webhook URL and secret, the event history with delivery state, and a manual retry per event. */
export function WebhooksPage() {
  const [events, setEvents] = useState<WebhookEvent[]>([])
  const [totalPages, setTotalPages] = useState(0)
  const [totalElements, setTotalElements] = useState(0)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [retrying, setRetrying] = useState<string | null>(null)

  const [webhookUrl, setWebhookUrl] = useState('')
  const [webhookSecret, setWebhookSecret] = useState('')
  const [configSaving, setConfigSaving] = useState(false)
  const [configSuccess, setConfigSuccess] = useState(false)
  const [configError, setConfigError] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const result = await listWebhookEvents(page, 20)
      setEvents(result.content)
      setTotalPages(result.totalPages)
      setTotalElements(result.totalElements)
    } catch {
      setError('Failed to load webhook events.')
    } finally {
      setLoading(false)
    }
  }, [page])

  useEffect(() => {
    document.title = 'Webhooks — FinFlow'
  }, [])
  useEffect(() => {
    load()
  }, [load])

  async function handleRetry(id: string) {
    setRetrying(id)
    try {
      const updated = await retryWebhookEvent(id)
      setEvents((prev) => prev.map((e) => (e.id === id ? updated : e)))
    } catch {
      // status stays unchanged
    } finally {
      setRetrying(null)
    }
  }

  async function handleConfigSave(e: React.FormEvent) {
    e.preventDefault()
    setConfigSaving(true)
    setConfigError(null)
    setConfigSuccess(false)
    try {
      await configWebhook(webhookUrl, webhookSecret)
      setConfigSuccess(true)
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { error?: string } } })?.response?.data?.error
      setConfigError(msg ?? 'Failed to save webhook config.')
    } finally {
      setConfigSaving(false)
    }
  }

  return (
    <div className="page-enter">
      <div className="page-header">
        <h1 className="page-title">Webhooks</h1>
        <p className="page-subtitle">Delivery logs and manual retry</p>
      </div>

      <div className="p-8 space-y-6">
        {/* Config form */}
        <div className="bg-white rounded-xl border border-border shadow-sm p-6">
          <h2 className="text-sm font-bold text-slate-900 mb-1">Webhook Configuration</h2>
          <p className="text-xs text-slate-400 mb-5">
            Events will be signed with HMAC-SHA256 using your secret.
          </p>

          {configSuccess && (
            <div className="mb-4 rounded-lg bg-emerald-50 border border-emerald-200 text-emerald-700 px-3 py-2 text-xs font-medium">
              Configuration saved successfully.
            </div>
          )}
          {configError && (
            <div className="mb-4 rounded-lg bg-red-50 border border-red-200 text-red-700 px-3 py-2 text-xs">
              {configError}
            </div>
          )}

          <form onSubmit={handleConfigSave} className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <Label htmlFor="webhook-url">Endpoint URL</Label>
              <Input
                id="webhook-url"
                type="url"
                autoComplete="url"
                placeholder="https://your-server.com/webhooks"
                value={webhookUrl}
                onChange={(e) => setWebhookUrl(e.target.value)}
                required
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="webhook-secret">Signing Secret (min 16 chars)</Label>
              <Input
                id="webhook-secret"
                type="password"
                autoComplete="new-password"
                placeholder="Shared HMAC secret"
                value={webhookSecret}
                onChange={(e) => setWebhookSecret(e.target.value)}
                minLength={16}
                required
              />
            </div>
            <div className="col-span-2 flex justify-end">
              <Button
                type="submit"
                size="sm"
                disabled={configSaving}
                className="shadow-sm shadow-indigo-200"
              >
                {configSaving ? 'Saving...' : 'Save Configuration'}
              </Button>
            </div>
          </form>
        </div>

        {/* Events log */}
        {error && (
          <div className="rounded-lg bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm">
            {error}
          </div>
        )}

        <div className="bg-white rounded-xl border border-border shadow-sm overflow-hidden">
          <div className="px-6 py-4 border-b border-border">
            <h2 className="text-sm font-bold text-slate-900">Delivery Events</h2>
          </div>

          {loading ? (
            <div className="divide-y divide-border">
              {Array.from({ length: 6 }).map((_, i) => (
                <div key={i} className="px-6 py-4 flex items-center gap-4 animate-pulse">
                  <div className="h-3 bg-slate-100 rounded w-28" />
                  <div className="h-3 bg-slate-100 rounded w-20" />
                  <div className="h-5 bg-slate-100 rounded-full w-16" />
                  <div className="h-3 bg-slate-100 rounded w-8" />
                  <div className="h-3 bg-slate-100 rounded w-32 ml-auto" />
                </div>
              ))}
            </div>
          ) : events.length === 0 ? (
            <div className="py-16 flex flex-col items-center gap-2 text-slate-400">
              <Webhook size={32} className="text-slate-200" />
              <p className="text-sm font-medium">No webhook events yet.</p>
            </div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-400 uppercase tracking-widest bg-slate-50/60">
                  <th className="px-6 py-3 text-left font-semibold">Event Type</th>
                  <th className="px-6 py-3 text-left font-semibold">Payment</th>
                  <th className="px-6 py-3 text-left font-semibold">Status</th>
                  <th className="px-6 py-3 text-right font-semibold">Attempts</th>
                  <th className="px-6 py-3 text-left font-semibold">Created</th>
                  <th className="px-6 py-3 text-left font-semibold" />
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {events.map((e) => (
                  <tr key={e.id} className="hover:bg-slate-50 transition-colors">
                    <td className="px-6 py-3.5 text-slate-700 text-xs font-semibold">
                      {e.eventType}
                    </td>
                    <td className="px-6 py-3.5 tabular text-slate-400 text-xs">
                      {truncateId(e.paymentId)}
                    </td>
                    <td className="px-6 py-3.5">
                      <WebhookStatusBadge status={e.status} />
                    </td>
                    <td className="px-6 py-3.5 text-right tabular text-slate-500 text-xs font-medium">
                      {e.attempts}
                    </td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">
                      {formatDate(e.createdAt)}
                    </td>
                    <td className="px-6 py-3.5">
                      {(e.status === 'FAILED' || e.status === 'DEAD_LETTER') && (
                        <button
                          onClick={() => handleRetry(e.id)}
                          disabled={retrying === e.id}
                          className="flex items-center gap-1.5 text-xs font-semibold text-indigo-600 hover:text-indigo-700 bg-indigo-50 hover:bg-indigo-100 px-2.5 py-1 rounded-md border border-indigo-200 transition-colors disabled:opacity-50"
                        >
                          <RotateCw size={11} className={retrying === e.id ? 'animate-spin' : ''} />
                          Retry
                        </button>
                      )}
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
