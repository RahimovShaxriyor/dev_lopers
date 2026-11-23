import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router';
import { useAuth } from './context';

/** Shows the page only to a logged-in visitor; others go to /login and come back here afterwards. */
export function RequireAuth({ children, pending }: { children: ReactNode; pending: ReactNode }) {
  const { session } = useAuth();
  const location = useLocation();
  if (session.status === 'checking') {
    return <>{pending}</>;
  }
  if (session.status === 'signedOut') {
    // During the page transition the old page is still on screen while the address is already /login:
    // redirecting again from there would loop (/login?next=/login?next=...).
    if (location.pathname === '/login' || location.pathname === '/register') {
      return null;
    }
    const next = encodeURIComponent(location.pathname + location.search);
    return <Navigate to={`/login?next=${next}`} replace />;
  }
  return <>{children}</>;
}
