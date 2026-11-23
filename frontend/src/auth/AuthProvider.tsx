import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { api } from '../api/endpoints';
import { onSessionChange, refreshSession, setAccessToken } from '../api/http';
import { AuthContext, type Auth, type Session } from './context';

/**
 * Login state of the site. When the page opens, the HttpOnly refresh cookie (if any) is exchanged for
 * an access token, so a returning visitor stays logged in without storing tokens in JavaScript.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session>({ status: 'checking' });

  useEffect(() => {
    let cancelled = false;
    refreshSession()
      .then((ok) => (ok ? api.me() : null))
      .then(
        (user) => !cancelled && setSession(user ? { status: 'signedIn', user } : { status: 'signedOut' }),
        () => !cancelled && setSession({ status: 'signedOut' }),
      );
    const unsubscribe = onSessionChange((signedIn) => {
      if (!signedIn) {
        setSession({ status: 'signedOut' });
      }
    });
    return () => {
      cancelled = true;
      unsubscribe();
    };
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    const tokens = await api.login(email, password);
    setAccessToken(tokens.accessToken);
    setSession({ status: 'signedIn', user: await api.me() });
  }, []);

  const register = useCallback(
    async (email: string, password: string) => {
      await api.register(email, password);
      await login(email, password);
    },
    [login],
  );

  const logout = useCallback(async () => {
    try {
      await api.logout();
    } finally {
      // even if the server cannot be reached, the visitor is logged out on this device
      setAccessToken(null);
      setSession({ status: 'signedOut' });
    }
  }, []);

  const value = useMemo<Auth>(() => ({ session, login, register, logout }), [session, login, register, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
