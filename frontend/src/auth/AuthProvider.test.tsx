// @vitest-environment jsdom
import { act, cleanup, render, screen } from '@testing-library/react';
import { useEffect } from 'react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setAccessToken } from '../api/http';
import { BookingProvider } from '../shared/booking/BookingProvider';
import { I18nProvider } from '../shared/i18n/I18nProvider';
import { SiteLayout } from '../site/SiteLayout';
import { AuthProvider } from './AuthProvider';
import { useAuth, type Auth } from './context';

type Handler = (init: RequestInit) => Promise<Response> | Response;

const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status });

/** A fake backend: path -> handler. */
function backend(routes: Record<string, Handler>) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit) => {
      const handler = routes[url.replace('/api', '')];
      return handler ? handler(init) : json(404, { code: 'NOT_FOUND' });
    }),
  );
}

let auth: Auth | null = null;
const keep = (value: Auth) => {
  auth = value;
};
function Probe() {
  const current = useAuth();
  useEffect(() => keep(current), [current]);
  return <p data-testid="session">{current.session.status}</p>;
}

const flush = () => act(async () => {
  await new Promise((resolve) => setTimeout(resolve, 0));
});

describe('AuthProvider', () => {
  beforeEach(() => {
    setAccessToken(null);
    auth = null;
  });
  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
  });

  it('a start-up check that fails after the visitor logged in does not log them out', async () => {
    let answerRefresh: (response: Response) => void = () => undefined;
    backend({
      '/auth/refresh': () => new Promise<Response>((resolve) => (answerRefresh = resolve)),
      '/auth/login': () => json(200, { accessToken: 'login', expiresIn: 900 }),
      '/users/me': () => json(200, { id: 'u1', email: 'a@b.uz', roles: ['USER'] }),
    });
    render(
      <AuthProvider>
        <Probe />
      </AuthProvider>,
    );
    expect(screen.getByTestId('session').textContent).toBe('checking');
    await act(async () => {
      await auth?.login('a@b.uz', 'password-1');
    });
    expect(screen.getByTestId('session').textContent).toBe('signedIn');
    answerRefresh(json(401, { code: 'INVALID_REFRESH_TOKEN' })); // the old cookie was not valid
    await flush();
    expect(screen.getByTestId('session').textContent).toBe('signedIn');
  });

  it('logout always ends the session here, even when the server cannot be reached, and forgets the checkout', async () => {
    backend({
      '/auth/refresh': () => json(200, { accessToken: 'cookie', expiresIn: 900 }),
      '/users/me': () => json(200, { id: 'u1', email: 'a@b.uz', roles: ['USER'] }),
      '/auth/logout': () => Promise.reject(new TypeError('Failed to fetch')),
    });
    sessionStorage.setItem('chipta.checkout.3', '{"bookingIds":[1],"paymentKeys":{}}');
    sessionStorage.setItem('chipta.selection', '{"eventId":3,"seatIds":[1]}');
    sessionStorage.setItem('chipta.locale-unrelated', 'kept');
    render(
      <AuthProvider>
        <Probe />
      </AuthProvider>,
    );
    await flush();
    expect(screen.getByTestId('session').textContent).toBe('signedIn');
    await act(async () => {
      await expect(auth?.logout()).resolves.toBeUndefined();
    });
    expect(screen.getByTestId('session').textContent).toBe('signedOut');
    expect(sessionStorage.getItem('chipta.checkout.3')).toBeNull();
    expect(sessionStorage.getItem('chipta.selection')).toBeNull();
    expect(sessionStorage.getItem('chipta.locale-unrelated')).toBe('kept');
  });

  it('sends a user who must change the password to the change-password screen from any page', async () => {
    backend({
      '/auth/refresh': () => json(200, { accessToken: 'cookie', expiresIn: 900, mustChangePassword: true }),
      '/users/me': () => json(200, { id: 'a1', email: 'admin@chipta.uz', roles: ['ADMIN'], mustChangePassword: true }),
    });
    const router = createMemoryRouter(
      [
        {
          element: <SiteLayout />,
          children: [
            { path: 'account', element: <p>account page</p> },
            { path: 'change-password', element: <p>change password page</p> },
          ],
        },
      ],
      { initialEntries: ['/account'] },
    );
    render(
      <I18nProvider>
        <AuthProvider>
          <BookingProvider>
            <RouterProvider router={router} />
          </BookingProvider>
        </AuthProvider>
      </I18nProvider>,
    );
    await flush();
    await flush();
    expect(router.state.location.pathname).toBe('/change-password');
    expect(await screen.findByText('change password page')).toBeTruthy();
  });

  it('keeps the session with the new token after a password change', async () => {
    const tokensSeen: (string | undefined)[] = [];
    backend({
      '/auth/refresh': () => json(200, { accessToken: 'cookie', expiresIn: 900, mustChangePassword: true }),
      '/users/me': (init) => {
        const token = (init.headers as Record<string, string>).Authorization;
        tokensSeen.push(token);
        return json(200, { id: 'a1', email: 'admin@chipta.uz', roles: ['ADMIN'], mustChangePassword: token === 'Bearer cookie' });
      },
      '/auth/change-password': () => json(200, { accessToken: 'after-change', expiresIn: 900, mustChangePassword: false }),
    });
    render(
      <AuthProvider>
        <Probe />
      </AuthProvider>,
    );
    await flush();
    expect(auth?.session).toMatchObject({ status: 'signedIn', user: { mustChangePassword: true } });
    await act(async () => {
      await auth?.changePassword('initial-password', 'brand-new-password');
    });
    expect(tokensSeen.at(-1)).toBe('Bearer after-change');
    expect(auth?.session).toMatchObject({ status: 'signedIn', user: { mustChangePassword: false } });
  });
});
