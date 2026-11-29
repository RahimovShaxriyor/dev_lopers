import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { api } from '../api/endpoints';
import { onSessionChange, refreshSession, setAccessToken } from '../api/http';
import type { TokenDto } from '../api/types';
import { clearCheckoutStorage } from '../shared/booking/checkoutStore';
import { AuthContext, type Auth, type Session } from './context';

/**
 * Login state of the site. When the page opens, the HttpOnly refresh cookie (if any) is exchanged for
 * an access token, so a returning visitor stays logged in without storing tokens in JavaScript.
 *
 * Every login, logout and password change starts a new <i>version</i> of the session: an answer that belongs to an
 * older version (for example the start-up check finishing after the visitor already logged in) is thrown away.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session>({ status: 'checking' });
  const version = useRef(0);

  useEffect(() => {
    const started = version.current;
    const current = () => started === version.current;
    refreshSession()
      .then((ok) => (ok && current() ? api.me() : null))
      .then(
        (user) => current() && setSession(user ? { status: 'signedIn', user } : { status: 'signedOut' }),
        () => current() && setSession({ status: 'signedOut' }),
      );
    const unsubscribe = onSessionChange((signedIn) => {
      if (!signedIn) {
        version.current += 1;
        setSession({ status: 'signedOut' });
        clearCheckoutStorage(); // the session ended by itself: nothing of the purchase stays for the next visitor
      }
    });
    return () => {
      version.current += 1; // StrictMode runs this effect twice: the first check must not win
      unsubscribe();
    };
  }, []);

  /**
   * Uses new tokens and loads the user; applied only if nothing newer happened meanwhile. {@code ifMeFails}: what to
   * show when the tokens are valid but /users/me did not answer (the password change itself already happened).
   */
  const start = useCallback(async (tokens: TokenDto, ifMeFails?: (current: Session) => Session) => {
    const mine = ++version.current;
    setAccessToken(tokens.accessToken);
    let user;
    try {
      user = await api.me();
    } catch (error) {
      if (!ifMeFails) {
        throw error;
      }
      if (mine === version.current) {
        setSession(ifMeFails);
      }
      return;
    }
    if (mine === version.current) {
      setSession({
        status: 'signedIn',
        user: { ...user, mustChangePassword: user.mustChangePassword ?? tokens.mustChangePassword ?? false },
      });
    }
  }, []);

  const login = useCallback(async (email: string, password: string) => start(await api.login(email, password)), [start]);

  const register = useCallback(
    async (email: string, password: string) => {
      await api.register(email, password);
      await login(email, password);
    },
    [login],
  );

  const changePassword = useCallback(
    async (currentPassword: string, newPassword: string) =>
      start(await api.changePassword(currentPassword, newPassword), (current) =>
        current.status === 'signedIn' ? { status: 'signedIn', user: { ...current.user, mustChangePassword: false } } : current,
      ),
    [start],
  );

  const logout = useCallback(async () => {
    version.current += 1;
    // the visitor is logged out on this device at once, even if the server cannot be reached
    setAccessToken(null);
    setSession({ status: 'signedOut' });
    clearCheckoutStorage();
    try {
      await api.logout();
    } catch {
      // the refresh cookie stays until it expires; nothing else to do here
    }
  }, []);

  const value = useMemo<Auth>(
    () => ({ session, login, register, logout, changePassword }),
    [session, login, register, logout, changePassword],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
