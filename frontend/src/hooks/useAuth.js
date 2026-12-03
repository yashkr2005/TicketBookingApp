import { useAuthStore } from '../store/authStore';

/** Convenience hook exposing auth state + actions. */
export function useAuth() {
  const user = useAuthStore((s) => s.user);
  const login = useAuthStore((s) => s.login);
  const register = useAuthStore((s) => s.register);
  const logout = useAuthStore((s) => s.logout);
  return { user, login, register, logout, isAuthenticated: Boolean(user) };
}