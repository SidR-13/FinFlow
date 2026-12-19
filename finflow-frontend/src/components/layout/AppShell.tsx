import { useMetricsStream } from '@/lib/useMetricsStream'
import { Outlet, NavLink, useNavigate } from 'react-router-dom'
import {
  LayoutDashboard,
  CreditCard,
  BookOpen,
  ShieldAlert,
  Webhook,
  Key,
  LogOut,
  ChevronRight,
} from 'lucide-react'
import { cn } from '@/lib/utils'
import { useAuthStore } from '@/store/authStore'
import FinFlowLogo from '@/components/ui/FinFlowLogo'

const navItems = [
  { to: '/dashboard', label: 'Dashboard', icon: LayoutDashboard },
  { to: '/payments', label: 'Payments', icon: CreditCard },
  { to: '/ledger', label: 'Ledger', icon: BookOpen },
  { to: '/fraud', label: 'Fraud Alerts', icon: ShieldAlert },
  { to: '/webhooks', label: 'Webhooks', icon: Webhook },
  { to: '/keys', label: 'API Keys', icon: Key },
]

/** The signed-in layout. It opens the live-metrics stream, so the stream lives as long as the layout. */
export function AppShell() {
  const { name, email, clearAuth } = useAuthStore()
  const navigate = useNavigate()
  useMetricsStream()

  function handleLogout() {
    clearAuth()
    navigate('/login')
  }

  const initials = name
    ? name
        .split(' ')
        .map((n) => n[0])
        .join('')
        .toUpperCase()
        .slice(0, 2)
    : '??'

  return (
    <div className="flex h-screen bg-[#f8fafc]">
      {/* Sidebar */}
      <aside className="w-60 flex-shrink-0 flex flex-col" style={{ backgroundColor: '#0f1117' }}>
        {/* Logo */}
        <div className="px-5 py-5 border-b border-white/[0.06]">
          <div className="flex items-center gap-2.5">
            <div className="w-7 h-7 rounded-lg bg-indigo-500 flex items-center justify-center flex-shrink-0 shadow-lg shadow-indigo-500/30">
              <FinFlowLogo size={15} className="text-white" />
            </div>
            <span className="text-white font-bold text-xl tracking-tight select-none">
              Fin<span className="text-indigo-400">Flow</span>
            </span>
          </div>
        </div>

        {/* Nav */}
        <nav className="flex-1 px-3 py-4 space-y-0.5 overflow-y-auto">
          <p className="px-2 py-1.5 text-[10px] font-semibold text-slate-600 uppercase tracking-widest mb-1">
            Overview
          </p>
          {navItems.slice(0, 2).map(({ to, label, icon: Icon }) => (
            <SidebarLink key={to} to={to} label={label} Icon={Icon} />
          ))}

          <p className="px-2 py-1.5 text-[10px] font-semibold text-slate-600 uppercase tracking-widest mt-4 mb-1">
            Finance
          </p>
          {navItems.slice(2).map(({ to, label, icon: Icon }) => (
            <SidebarLink key={to} to={to} label={label} Icon={Icon} />
          ))}
        </nav>

        {/* User */}
        <div className="px-3 py-3 border-t border-white/[0.06]">
          <div className="flex items-center gap-2.5 px-2 py-2 rounded-md group">
            <div className="w-7 h-7 rounded-full bg-indigo-500/20 flex items-center justify-center flex-shrink-0">
              <span className="text-indigo-300 text-xs font-semibold">{initials}</span>
            </div>
            <div className="flex-1 min-w-0">
              <p className="text-xs font-medium text-slate-200 truncate leading-tight">{name}</p>
              <p className="text-[11px] text-slate-500 truncate leading-tight">{email}</p>
            </div>
            <button
              onClick={handleLogout}
              title="Sign out"
              className="text-slate-600 hover:text-slate-300 transition-colors p-0.5 rounded"
            >
              <LogOut size={13} />
            </button>
          </div>
        </div>
      </aside>

      {/* Main content */}
      <main className="flex-1 overflow-y-auto bg-[#f8fafc]">
        <Outlet />
      </main>
    </div>
  )
}

function SidebarLink({ to, label, Icon }: { to: string; label: string; Icon: React.ElementType }) {
  return (
    <NavLink
      to={to}
      className={({ isActive }) =>
        cn(
          'flex items-center gap-2.5 px-2 py-2 rounded-md text-[13px] font-medium transition-all duration-200 group',
          isActive
            ? 'bg-indigo-500/15 text-indigo-300'
            : 'text-slate-400 hover:text-slate-200 hover:bg-white/[0.05]',
        )
      }
    >
      {({ isActive }) => (
        <>
          <Icon
            size={15}
            className={cn(
              'flex-shrink-0 transition-colors',
              isActive ? 'text-indigo-400' : 'text-slate-500 group-hover:text-slate-300',
            )}
          />
          <span className="flex-1">{label}</span>
          {isActive && <ChevronRight size={12} className="text-indigo-500/60" />}
        </>
      )}
    </NavLink>
  )
}
