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

/**
 * The signed-in merchant and their token. Persisted to localStorage under "finflow-auth" so that a
 * page reload keeps the session; a 401 from the server clears it.
 */
export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      token: null,
      merchantId: null,
      email: null,
      name: null,
      setAuth: (token, merchantId, email, name) => set({ token, merchantId, email, name }),
      clearAuth: () => set({ token: null, merchantId: null, email: null, name: null }),
    }),
    { name: 'finflow-auth' },
  ),
)
