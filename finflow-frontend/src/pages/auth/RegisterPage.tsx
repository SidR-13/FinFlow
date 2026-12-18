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
    text: 'Idempotent payment APIs — never charge twice',
  },
  {
    icon: BookOpen,
    text: 'Double-entry ledger — every cent accounted for',
  },
  {
    icon: Zap,
    text: 'Real-time fraud detection — stop bad transactions instantly',
  },
]

/** Creates a merchant account and signs it in. */
export function RegisterPage() {
  const navigate = useNavigate()
  const setAuth = useAuthStore((s) => s.setAuth)

  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setError(null)
    setLoading(true)
    try {
      const { data } = await api.post('/api/auth/register', { name, email, password })
      setAuth(data.token, data.merchantId, data.email, data.name)
      navigate('/dashboard')
    } catch (err: unknown) {
      const resp = (err as { response?: { data?: { message?: string; error?: string } } })?.response
      const message = resp?.data?.message ?? resp?.data?.error ?? 'Registration failed'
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
            <h1 className="text-3xl font-bold text-white leading-snug">Start accepting payments</h1>
            <p className="text-slate-400 text-base leading-relaxed">
              Join thousands of merchants processing payments with FinFlow. Get up and running in
              minutes.
            </p>
          </div>

          <ul className="space-y-5">
            {FEATURES.map(({ icon: Icon, text }) => (
              <li key={text} className="flex items-start gap-4">
                <div className="mt-0.5 flex-shrink-0 w-8 h-8 rounded-lg bg-indigo-500/15 flex items-center justify-center">
                  <Icon size={16} className="text-indigo-400" />
                </div>
                <span className="text-slate-300 text-sm leading-relaxed">{text}</span>
              </li>
            ))}
          </ul>
        </div>

        <p className="text-slate-600 text-xs">© 2026 FinFlow. All rights reserved.</p>
      </div>

      {/* RIGHT PANEL */}
      <div className="flex flex-1 flex-col items-center justify-center bg-white px-6 py-12 lg:px-16">
        {/* Mobile logo */}
        <div className="flex lg:hidden items-center gap-2.5 mb-8">
          <div className="flex items-center justify-center w-10 h-10 rounded-xl bg-indigo-500/10">
            <FinFlowLogo size={22} className="text-indigo-500" />
          </div>
          <span className="text-xl font-bold text-slate-900 tracking-tight">FinFlow</span>
        </div>

        <div className="w-full max-w-sm space-y-7">
          <div className="space-y-1">
            <h2 className="text-2xl font-bold text-slate-900">Create your account</h2>
            <p className="text-slate-500 text-sm">Register your merchant account to get started</p>
          </div>

          <form onSubmit={handleSubmit} className="space-y-5">
            {error && (
              <div className="p-3 bg-red-50 border border-red-200 rounded-lg text-sm text-red-600">
                {error}
              </div>
            )}

            <div className="space-y-1.5">
              <Label htmlFor="name" className="text-slate-700 font-medium text-sm">
                Business name
              </Label>
              <Input
                id="name"
                type="text"
                placeholder="Acme Corp"
                value={name}
                onChange={(e) => setName(e.target.value)}
                required
                minLength={2}
                maxLength={100}
                autoComplete="organization"
                className="h-10 bg-slate-50 border-slate-200 focus:border-indigo-400 focus:ring-indigo-400/20"
              />
            </div>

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
                placeholder="At least 8 characters"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                minLength={8}
                autoComplete="new-password"
                className="h-10 bg-slate-50 border-slate-200 focus:border-indigo-400 focus:ring-indigo-400/20"
              />
            </div>

            <Button
              type="submit"
              disabled={loading}
              className="w-full h-11 bg-indigo-600 hover:bg-indigo-700 text-white font-semibold text-sm transition-colors"
            >
              {loading ? 'Creating account...' : 'Create account'}
            </Button>
          </form>

          <p className="text-center text-sm text-slate-500">
            Already have an account?{' '}
            <Link to="/login" className="text-indigo-600 hover:text-indigo-700 font-semibold">
              Sign in
            </Link>
          </p>
        </div>
      </div>
    </div>
  )
}
