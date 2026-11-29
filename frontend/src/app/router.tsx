import { lazy, Suspense, type ComponentType, type ReactNode } from 'react';
import { createBrowserRouter } from 'react-router';
import { RequireAuth } from '../auth/RequireAuth';
import { HomePage } from '../site/HomePage';
import { NotFoundPage } from '../site/NotFoundPage';
import { SiteLayout } from '../site/SiteLayout';
import { Loading } from '../site/States';
import { RootLayout } from './RootLayout';

/** A page in its own chunk: the home page does not download the checkout, the account or the seat map. */
function page<K extends string>(load: () => Promise<Record<K, ComponentType>>, name: K) {
  const Page = lazy<ComponentType>(() => load().then((module) => ({ default: module[name] as ComponentType })));
  return (
    <Suspense fallback={<Loading tall />}>
      <Page />
    </Suspense>
  );
}

const protect = (content: ReactNode) => <RequireAuth pending={<Loading tall />}>{content}</RequireAuth>;

export const router = createBrowserRouter([
  {
    element: <RootLayout />,
    children: [
      {
        element: <SiteLayout />,
        children: [
          { index: true, element: <HomePage /> },
          { path: 'events/:eventId', element: page(() => import('../site/EventPage'), 'EventPage') },
          { path: 'events/:eventId/seats', element: page(() => import('../site/SeatsPage'), 'SeatsPage') },
          {
            path: 'events/:eventId/checkout',
            element: protect(page(() => import('../site/CheckoutPage'), 'CheckoutPage')),
          },
          { path: 'tickets/:ticketId', element: protect(page(() => import('../site/TicketPage'), 'TicketPage')) },
          { path: 'login', element: page(() => import('../site/AuthPage'), 'LoginPage') },
          { path: 'register', element: page(() => import('../site/AuthPage'), 'RegisterPage') },
          { path: 'account', element: protect(page(() => import('../site/AccountPage'), 'AccountPage')) },
          {
            path: 'change-password',
            element: protect(page(() => import('../site/ChangePasswordPage'), 'ChangePasswordPage')),
          },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]);
