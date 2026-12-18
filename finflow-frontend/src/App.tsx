import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom'
import { ProtectedRoute } from '@/components/ProtectedRoute'
import { AppShell } from '@/components/layout/AppShell'
import { LoginPage } from '@/pages/auth/LoginPage'
import { RegisterPage } from '@/pages/auth/RegisterPage'
import { DashboardPage } from '@/pages/DashboardPage'
import { PaymentsPage } from '@/pages/PaymentsPage'
import { LedgerPage } from '@/pages/LedgerPage'
import { FraudPage } from '@/pages/FraudPage'
import { WebhooksPage } from '@/pages/WebhooksPage'
import { ApiKeysPage } from '@/pages/ApiKeysPage'
import { PaymentDetailPage } from '@/pages/PaymentDetailPage'

/**
 * The routes. Everything except login and register sits inside `ProtectedRoute`, which only
 * checks that a token is present; the server decides whether the token is valid.
 */
export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route
          path="/"
          element={
            <ProtectedRoute>
              <AppShell />
            </ProtectedRoute>
          }
        >
          <Route index element={<Navigate to="/dashboard" replace />} />
          <Route path="dashboard" element={<DashboardPage />} />
          <Route path="payments" element={<PaymentsPage />} />
          <Route path="payments/:id" element={<PaymentDetailPage />} />
          <Route path="ledger" element={<LedgerPage />} />
          <Route path="fraud" element={<FraudPage />} />
          <Route path="webhooks" element={<WebhooksPage />} />
          <Route path="keys" element={<ApiKeysPage />} />
        </Route>
        <Route path="*" element={<Navigate to="/dashboard" replace />} />
      </Routes>
    </BrowserRouter>
  )
}
