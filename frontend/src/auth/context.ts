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
  /** Never fails: if the server cannot be reached, the visitor is still logged out on this device. */
  logout: () => Promise<void>;
  /** Changes the password and keeps this session with the new tokens (other sessions end). */
  changePassword: (currentPassword: string, newPassword: string) => Promise<void>;
}

/** The first administrator must replace the password from .env before anything else (403 PASSWORD_CHANGE_REQUIRED). */
export function mustChangePassword(session: Session): boolean {
  return session.status === 'signedIn' && session.user.mustChangePassword === true;
}

export const AuthContext = createContext<Auth | null>(null);

export function useAuth(): Auth {
  const auth = useContext(AuthContext);
  if (!auth) {
    throw new Error('useAuth must be used inside <AuthProvider>');
  }
  return auth;
}
