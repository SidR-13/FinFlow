import { useEffect, useState, useCallback } from 'react'
import { Plus, Trash2, Copy, Check, AlertTriangle, Key } from 'lucide-react'
import { formatDate } from '@/lib/formatters'
import { listApiKeys, createApiKey, deleteApiKey, type ApiKey, type ApiKeyCreated } from '@/lib/api'
import { Button } from '@/components/ui/button'

/** Create, list and revoke API keys. A new key is shown once, because only its hash is stored. */
export function ApiKeysPage() {
  const [keys, setKeys] = useState<ApiKey[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [creating, setCreating] = useState(false)
  const [newKey, setNewKey] = useState<ApiKeyCreated | null>(null)
  const [copied, setCopied] = useState(false)
  const [deletingId, setDeletingId] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const result = await listApiKeys()
      setKeys(result)
    } catch (err: unknown) {
      const status = (err as { response?: { status?: number } })?.response?.status
      const msg = (err as { response?: { data?: { error?: string; message?: string } } })?.response
        ?.data
      setError(
        `Failed to load API keys (HTTP ${status ?? 'network error'}). ${msg?.error ?? msg?.message ?? ''}`.trim(),
      )
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    document.title = 'API Keys — FinFlow'
  }, [])
  useEffect(() => {
    load()
  }, [load])

  async function handleCreate() {
    setCreating(true)
    setError(null)
    try {
      const created = await createApiKey()
      setNewKey(created)
      load()
    } catch {
      setError('Failed to generate API key.')
    } finally {
      setCreating(false)
    }
  }

  async function handleDelete(id: string) {
    setDeletingId(id)
    try {
      await deleteApiKey(id)
      setKeys((prev) => prev.filter((k) => k.id !== id))
    } catch {
      setError('Failed to revoke API key.')
    } finally {
      setDeletingId(null)
    }
  }

  async function handleCopy() {
    if (!newKey) return
    await navigator.clipboard.writeText(newKey.apiKey)
    setCopied(true)
    setTimeout(() => setCopied(false), 2000)
  }

  return (
    <div className="page-enter">
      <div className="page-header flex items-start justify-between">
        <div>
          <h1 className="page-title">API Keys</h1>
          <p className="page-subtitle">Generate, view, and revoke merchant API keys</p>
        </div>
        <Button
          onClick={handleCreate}
          disabled={creating}
          className="mt-1 flex items-center gap-1.5 shadow-sm shadow-indigo-200"
        >
          <Plus size={15} />
          {creating ? 'Generating...' : 'New Key'}
        </Button>
      </div>

      <div className="p-8 space-y-5">
        {error && (
          <div className="rounded-lg bg-red-50 border border-red-200 text-red-700 px-4 py-3 text-sm">
            {error}
          </div>
        )}

        {/* New key reveal — dark, high-contrast */}
        {newKey && (
          <div className="rounded-xl bg-slate-900 border border-slate-700 p-5">
            <div className="flex items-center gap-2 mb-1">
              <AlertTriangle size={14} className="text-amber-400 flex-shrink-0" />
              <p className="text-sm font-bold text-white">New API Key Generated</p>
            </div>
            <p className="text-xs text-slate-400 mb-4 ml-5">
              This key is shown <span className="text-amber-400 font-semibold">only once</span>.
              Copy it now — it cannot be retrieved again.
            </p>
            <div className="flex items-center gap-3">
              <code className="flex-1 bg-slate-800 border border-slate-600 rounded-lg px-4 py-3 text-sm tabular text-emerald-400 break-all font-mono leading-relaxed">
                {newKey.apiKey}
              </code>
              <button
                onClick={handleCopy}
                className={`flex items-center gap-1.5 text-xs font-semibold px-4 py-3 rounded-lg border transition-all whitespace-nowrap ${
                  copied
                    ? 'bg-emerald-600 text-white border-emerald-600'
                    : 'bg-slate-700 text-slate-200 border-slate-600 hover:bg-slate-600'
                }`}
              >
                {copied ? <Check size={13} /> : <Copy size={13} />}
                {copied ? 'Copied!' : 'Copy Key'}
              </button>
            </div>
            <button
              onClick={() => setNewKey(null)}
              className="mt-4 text-xs text-slate-500 hover:text-slate-300 transition-colors"
            >
              Dismiss
            </button>
          </div>
        )}

        <div className="bg-white rounded-xl border border-border shadow-sm overflow-hidden">
          {loading ? (
            <div className="divide-y divide-border">
              {Array.from({ length: 3 }).map((_, i) => (
                <div key={i} className="px-6 py-4 flex items-center gap-4 animate-pulse">
                  <div className="h-3 bg-slate-100 rounded w-28" />
                  <div className="h-5 bg-slate-100 rounded-full w-12" />
                  <div className="h-3 bg-slate-100 rounded w-32 ml-auto" />
                  <div className="h-3 bg-slate-100 rounded w-24" />
                </div>
              ))}
            </div>
          ) : keys.length === 0 ? (
            <div className="py-16 flex flex-col items-center gap-2 text-slate-400">
              <Key size={32} className="text-slate-200" />
              <p className="text-sm font-medium">No API keys for this account.</p>
              <p className="text-xs text-slate-300">
                Click <strong className="text-slate-400">New Key</strong> to generate your first
                key.
              </p>
            </div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-border text-xs text-slate-400 uppercase tracking-widest bg-slate-50/60">
                  <th className="px-6 py-3 text-left font-semibold">Prefix</th>
                  <th className="px-6 py-3 text-left font-semibold">Status</th>
                  <th className="px-6 py-3 text-left font-semibold">Last Used</th>
                  <th className="px-6 py-3 text-left font-semibold">Created</th>
                  <th className="px-6 py-3 text-left font-semibold" />
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {keys.map((k) => (
                  <tr key={k.id} className="hover:bg-slate-50 transition-colors">
                    <td className="px-6 py-3.5 tabular text-slate-900 text-sm font-semibold font-mono">
                      {k.prefix}
                      <span className="text-slate-400">•••</span>
                    </td>
                    <td className="px-6 py-3.5">
                      <span
                        className={`text-xs font-semibold px-2 py-0.5 rounded-full border ${
                          k.active
                            ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                            : 'bg-slate-100 text-slate-500 border-slate-200'
                        }`}
                      >
                        {k.active ? 'Active' : 'Revoked'}
                      </span>
                    </td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">
                      {k.lastUsedAt ? formatDate(k.lastUsedAt) : 'Never'}
                    </td>
                    <td className="px-6 py-3.5 text-slate-400 text-xs">
                      {formatDate(k.createdAt)}
                    </td>
                    <td className="px-6 py-3.5">
                      {k.active && (
                        <button
                          onClick={() => handleDelete(k.id)}
                          disabled={deletingId === k.id}
                          className="flex items-center gap-1 text-xs font-semibold text-red-500 hover:text-red-600 hover:bg-red-50 px-2 py-1 rounded-md border border-transparent hover:border-red-200 transition-all disabled:opacity-50"
                        >
                          <Trash2 size={11} />
                          Revoke
                        </button>
                      )}
                    </td>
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
