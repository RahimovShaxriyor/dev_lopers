import { createContext, useContext } from 'react';
import type { UserDto } from '../api/types';

export type Session =
  /** Checking the refresh cookie right after the page opens. */
  | { status: 'checking' }
  | { status: 'signedOut' }
  | { status: 'signedIn'; user: UserDto };

export interface Auth {
  session: Session;
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
}

export const AuthContext = createContext<Auth | null>(null);

export function useAuth(): Auth {
  const auth = useContext(AuthContext);
  if (!auth) {
    throw new Error('useAuth must be used inside <AuthProvider>');
  }
  return auth;
}
