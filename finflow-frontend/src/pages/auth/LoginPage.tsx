import { useState } from 'react'
import { useNavigate, Link } from 'react-router-dom'
import { Shield, BookOpen, Zap } from 'lucide-react'
import { useAuthStore } from '@/store/authStore'
import api from '@/lib/api'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import FinFlowLogo from '@/components/ui/FinFlowLogo'

const FEATURES = [
  {
    icon: Shield,
    title: 'Idempotent by design',
    description: 'The same request never processes twice — guaranteed at the API level.',
  },
  {
    icon: BookOpen,
    title: 'Double-entry ledger',
    description: 'Every transaction balanced to the cent. Full audit trail, always.',
  },
  {
    icon: Zap,
    title: 'Fraud scored before money moves',
    description: 'Real-time risk assessment blocks bad transactions before they complete.',
  },
]

/** Email and password login, plus buttons that sign in to the seeded demo accounts. */
export function LoginPage() {
  const navigate = useNavigate()
  const setAuth = useAuthStore((s) => s.setAuth)

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setError(null)
    setLoading(true)
    try {
      const { data } = await api.post('/api/auth/login', { email, password })
      setAuth(data.token, data.merchantId, data.email, data.name)
      navigate('/dashboard')
    } catch (err: unknown) {
      const message =
        (err as { response?: { data?: { message?: string } } })?.response?.data?.message ??
        'Invalid email or password'
      setError(message)
    } finally {
      setLoading(false)
    }
  }

  async function loginAs(email: string) {
    setEmail(email)
    setPassword('password123')
    setError(null)
    setLoading(true)
    try {
      const { data } = await api.post('/api/auth/login', { email, password: 'password123' })
      setAuth(data.token, data.merchantId, data.email, data.name)
      navigate('/dashboard')
    } catch (err: unknown) {
      const message =
        (err as { response?: { data?: { message?: string } } })?.response?.data?.message ??
        'Invalid email or password'
      setError(message)
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="min-h-screen flex">
      {/* LEFT PANEL */}
      <div
        className="hidden lg:flex flex-col justify-between w-[45%] px-12 py-10"
        style={{ backgroundColor: '#0f1117' }}
      >
        <div className="flex items-center gap-3">
          <div className="flex items-center justify-center w-12 h-12 rounded-xl bg-indigo-500/15">
            <FinFlowLogo size={28} className="text-indigo-400" />
          </div>
          <span className="text-xl font-bold text-white tracking-tight">FinFlow</span>
        </div>

        <div className="space-y-10">
          <div className="space-y-3">
            <h1 className="text-3xl font-bold text-white leading-snug">
              Every payment. Every cent. Accounted for.
            </h1>
            <p className="text-slate-400 text-base leading-relaxed">
              The merchant platform built on financial precision — not just payment processing.
            </p>
          </div>

          <ul className="space-y-7">
            {FEATURES.map(({ icon: Icon, title, description }) => (
              <li key={title} className="flex items-start gap-4">
                <div className="mt-0.5 flex-shrink-0 w-8 h-8 rounded-lg bg-indigo-500/15 flex items-center justify-center">
                  <Icon size={16} className="text-indigo-400" />
                </div>
                <div className="space-y-0.5">
                  <p className="text-white font-semibold text-sm">{title}</p>
                  <p className="text-slate-400 text-sm leading-relaxed">{description}</p>
                </div>
              </li>
            ))}
          </ul>
        </div>

        <p className="text-slate-600 text-xs">© 2026 FinFlow. All rights reserved.</p>
      </div>

      {/* RIGHT PANEL */}
      <div className="w-full lg:w-[55%] h-screen flex items-center justify-center bg-white">
        <div className="max-w-md w-full px-12 space-y-7">
          {/* Mobile logo */}
          <div className="flex lg:hidden items-center gap-2.5 mb-2">
            <div className="flex items-center justify-center w-10 h-10 rounded-xl bg-indigo-500/10">
              <FinFlowLogo size={22} className="text-indigo-500" />
            </div>
            <span className="text-xl font-bold text-slate-900 tracking-tight">FinFlow</span>
          </div>

          <div className="space-y-1">
            <h2 className="text-2xl font-bold text-slate-900">Welcome back</h2>
            <p className="text-slate-500 text-sm">Sign in to your merchant account</p>
          </div>

          <form onSubmit={handleSubmit} className="space-y-5">
            {error && (
              <div className="p-3 bg-red-50 border border-red-200 rounded-lg text-sm text-red-600">
                {error}
              </div>
            )}

            <div className="space-y-1.5">
              <Label htmlFor="email" className="text-slate-700 font-medium text-sm">
                Email
              </Label>
              <Input
                id="email"
                type="email"
                placeholder="merchant@company.com"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                required
                autoComplete="email"
                className="h-10 bg-slate-50 border-slate-200 focus:border-indigo-400 focus:ring-indigo-400/20"
              />
            </div>

            <div className="space-y-1.5">
              <Label htmlFor="password" className="text-slate-700 font-medium text-sm">
                Password
              </Label>
              <Input
                id="password"
                type="password"
                placeholder="••••••••"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                autoComplete="current-password"
                className="h-10 bg-slate-50 border-slate-200 focus:border-indigo-400 focus:ring-indigo-400/20"
              />
            </div>

            <div className="rounded-lg border border-slate-200 overflow-hidden">
              <p className="px-3.5 py-2 text-xs font-semibold text-slate-400 uppercase tracking-widest bg-slate-50 border-b border-slate-200">
                Try a demo account
              </p>
              <button
                type="button"
                onClick={() => loginAs('demo@finflow.dev')}
                disabled={loading}
                className="w-full px-3.5 py-3 text-left hover:bg-indigo-50/60 transition-colors cursor-pointer"
              >
                <div className="flex items-center gap-2 mb-0.5">
                  <span className="text-sm font-semibold text-slate-800">Demo Corp</span>
                  <span className="px-1.5 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-100 text-emerald-700">
                    Recommended
                  </span>
                </div>
                <p className="text-xs text-slate-400 font-mono">demo@finflow.dev</p>
                <p className="text-xs text-slate-400 mt-0.5">
                  Full dataset — payments, fraud, ledger
                </p>
              </button>
              <div className="border-t border-slate-100" />
              <button
                type="button"
                onClick={() => loginAs('acme@finflow.dev')}
                disabled={loading}
                className="w-full px-3.5 py-3 text-left hover:bg-indigo-50/60 transition-colors cursor-pointer"
              >
                <p className="text-sm font-semibold text-slate-800 mb-0.5">Acme Payments</p>
                <p className="text-xs text-slate-400 font-mono">acme@finflow.dev</p>
                <p className="text-xs text-slate-400 mt-0.5">Empty account — start fresh</p>
              </button>
            </div>

            <Button
              type="submit"
              disabled={loading}
              className="w-full h-11 bg-indigo-600 hover:bg-indigo-700 text-white font-semibold text-sm transition-colors"
            >
              {loading ? 'Signing in...' : 'Sign in'}
            </Button>
          </form>

          <p className="text-center text-sm text-slate-500">
            Don&apos;t have an account?{' '}
            <Link to="/register" className="text-indigo-600 hover:text-indigo-700 font-semibold">
              Create one
            </Link>
          </p>
        </div>
      </div>
    </div>
  )
}
