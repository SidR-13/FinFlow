import { useEffect } from 'react'
import { create } from 'zustand'
import { API_BASE, type MetricsOverview } from './api'
import { useAuthStore } from '@/store/authStore'

/** The newest metrics pushed by the server, or null before the first push. */
export const useLiveMetrics = create<{ metrics: MetricsOverview | null }>(() => ({ metrics: null }))

const RECONNECT_MS = 5_000

/**
 * One live-metrics stream for as long as the signed-in layout is shown. Mounted there, not on the
 * dashboard, so that changing pages does not cancel a request. The server ends a stream after five
 * minutes, so reconnect.
 */
export function useMetricsStream() {
  const token = useAuthStore((s) => s.token)

  useEffect(() => {
    if (!token) return
    const ctrl = new AbortController()
    let timer: number

    async function connect() {
      try {
        const res = await fetch(`${API_BASE}/api/v1/metrics/stream`, {
          headers: { Authorization: `Bearer ${token}` },
          signal: ctrl.signal,
        })
        if (res.status === 401 || res.status === 403) return
        if (res.ok && res.body) await read(res.body)
      } catch {
        // cancelled, or the connection dropped
      }
      if (!ctrl.signal.aborted) timer = window.setTimeout(connect, RECONNECT_MS)
    }

    // Deferred, so that React's development-mode double mount cancels the timer, not a request.
    timer = window.setTimeout(connect, 0)
    return () => {
      window.clearTimeout(timer)
      ctrl.abort()
      useLiveMetrics.setState({ metrics: null }) // never show one merchant's figures to the next
    }
  }, [token])
}

async function read(body: ReadableStream<Uint8Array>) {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  while (true) {
    const { done, value } = await reader.read()
    if (done) return
    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() ?? ''
    for (const line of lines) {
      if (!line.startsWith('data:')) continue
      try {
        useLiveMetrics.setState({ metrics: JSON.parse(line.slice(5).trim()) as MetricsOverview })
      } catch {
        /* ignore a malformed event */
      }
    }
  }
}
