import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { refreshAccessToken, setSessionEndedHandler } from '../api/client';
import { authApi } from '../api/endpoints';
import { session } from '../api/session';
import type { User } from '../api/types';

type AuthState =
  | { status: 'loading'; user: null }
  | { status: 'anonymous'; user: null }
  | { status: 'authenticated'; user: User };

interface AuthContextValue {
  state: AuthState;
  login(email: string, password: string): Promise<void>;
  register(email: string, password: string): Promise<void>;
  logout(): Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({ status: 'loading', user: null });

  useEffect(() => {
    setSessionEndedHandler(() => setState({ status: 'anonymous', user: null }));
    return () => setSessionEndedHandler(null);
  }, []);

  // On page load there is no access token in memory, but a refresh token may survive in sessionStorage.
  useEffect(() => {
    let cancelled = false;
    async function restore() {
      if (!session.refreshToken || !(await refreshAccessToken())) {
        if (!cancelled) setState({ status: 'anonymous', user: null });
        return;
      }
      try {
        const user = await authApi.me();
        if (!cancelled) setState({ status: 'authenticated', user });
      } catch {
        if (!cancelled) setState({ status: 'anonymous', user: null });
      }
    }
    void restore();
    return () => {
      cancelled = true;
    };
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    await authApi.login(email, password);
    const user = await authApi.me();
    setState({ status: 'authenticated', user });
  }, []);

  const register = useCallback(
    async (email: string, password: string) => {
      await authApi.register(email, password);
      await login(email, password);
    },
    [login],
  );

  const logout = useCallback(async () => {
    await authApi.logout();
    session.clear();
    setState({ status: 'anonymous', user: null });
  }, []);

  const value = useMemo(() => ({ state, login, register, logout }), [state, login, register, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used inside <AuthProvider>');
  }
  return context;
}

/** For pages that only render for a signed-in user (the route guard guarantees it). */
export function useUser(): User {
  const { state } = useAuth();
  if (state.status !== 'authenticated') {
    throw new Error('useUser called without a signed-in user');
  }
  return state.user;
}
