import { create } from 'zustand'
import { persist } from 'zustand/middleware'

interface AuthState {
  token: string | null
  merchantId: string | null
  email: string | null
  name: string | null
  setAuth: (token: string, merchantId: string, email: string, name: string) => void
  clearAuth: () => void
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      token: null,
      merchantId: null,
      email: null,
      name: null,
      setAuth: (token, merchantId, email, name) =>
        set({ token, merchantId, email, name }),
      clearAuth: () =>
        set({ token: null, merchantId: null, email: null, name: null }),
    }),
    { name: 'finflow-auth' },
  ),
)
