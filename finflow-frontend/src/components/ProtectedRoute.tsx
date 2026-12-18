import { Navigate } from 'react-router-dom'
import { useAuthStore } from '@/store/authStore'

interface Props {
  children: React.ReactNode
}

/**
 * Sends a signed-out visitor to the login page. It checks only that a token exists: an expired or
 * revoked one is caught when the server answers 401 (see session.ts and the interceptor in api.ts).
 */
export function ProtectedRoute({ children }: Props) {
  const token = useAuthStore((s) => s.token)
  if (!token) return <Navigate to="/login" replace />
  return <>{children}</>
}
