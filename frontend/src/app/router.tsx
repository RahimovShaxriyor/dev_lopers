import type { ReactNode } from 'react';
import { createBrowserRouter } from 'react-router';
import { RequireAuth } from '../auth/RequireAuth';
import { AccountPage } from '../site/AccountPage';
import { AuthPage } from '../site/AuthPage';
import { CheckoutPage } from '../site/CheckoutPage';
import { EventPage } from '../site/EventPage';
import { HomePage } from '../site/HomePage';
import { NotFoundPage } from '../site/NotFoundPage';
import { SeatsPage } from '../site/SeatsPage';
import { SiteLayout } from '../site/SiteLayout';
import { Loading } from '../site/States';
import { TicketPage } from '../site/TicketPage';
import { RootLayout } from './RootLayout';

const protect = (page: ReactNode) => <RequireAuth pending={<Loading tall />}>{page}</RequireAuth>;

export const router = createBrowserRouter([
  {
    element: <RootLayout />,
    children: [
      {
        element: <SiteLayout />,
        children: [
          { index: true, element: <HomePage /> },
          { path: 'events/:eventId', element: <EventPage /> },
          { path: 'events/:eventId/seats', element: <SeatsPage /> },
          { path: 'events/:eventId/checkout', element: protect(<CheckoutPage />) },
          { path: 'tickets/:ticketId', element: protect(<TicketPage />) },
          { path: 'login', element: <AuthPage mode="login" /> },
          { path: 'register', element: <AuthPage mode="register" /> },
          { path: 'account', element: protect(<AccountPage />) },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]);
