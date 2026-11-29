import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from './ApiError';
import { isBookingDto } from './guards';
import { hasAccessToken, onSessionChange, refreshSession, request, setAccessToken } from './http';

type Reply = { status: number; body?: unknown };

/** A fake backend: each call returns the next reply for its path. */
function fakeBackend(replies: Record<string, Reply[]>) {
  const calls: { path: string; headers: Record<string, string> }[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit) => {
      const path = url.replace('/api', '');
      calls.push({ path, headers: init.headers as Record<string, string> });
      const reply = replies[path]?.shift() ?? { status: 404, body: { code: 'NOT_FOUND' } };
      return new Response(reply.body === undefined ? null : JSON.stringify(reply.body), { status: reply.status });
    }),
  );
  return calls;
}

describe('http client', () => {
  beforeEach(() => setAccessToken(null));
  afterEach(() => vi.unstubAllGlobals());

  it('refreshes the session once on 401 and repeats the call with the new token', async () => {
    setAccessToken('old');
    const calls = fakeBackend({
      '/bookings/1': [{ status: 401, body: { code: 'INVALID_TOKEN' } }, { status: 200, body: { id: 1 } }],
      '/auth/refresh': [{ status: 200, body: { accessToken: 'new', expiresIn: 900 } }],
    });
    await expect(request('/bookings/1')).resolves.toEqual({ id: 1 });
    expect(calls.map((call) => call.path)).toEqual(['/bookings/1', '/auth/refresh', '/bookings/1']);
    expect(calls[0]?.headers.Authorization).toBe('Bearer old');
    expect(calls[1]?.headers['X-Refresh-Mode']).toBe('cookie');
    expect(calls[2]?.headers.Authorization).toBe('Bearer new');
  });

  it('shares one refresh between parallel calls', async () => {
    setAccessToken('old');
    const calls = fakeBackend({
      '/a': [{ status: 401 }, { status: 200, body: 'a' }],
      '/b': [{ status: 401 }, { status: 200, body: 'b' }],
      '/auth/refresh': [{ status: 200, body: { accessToken: 'new', expiresIn: 900 } }],
    });
    await expect(Promise.all([request('/a'), request('/b')])).resolves.toEqual(['a', 'b']);
    expect(calls.filter((call) => call.path === '/auth/refresh')).toHaveLength(1);
  });

  it('ends the session when the refresh fails', async () => {
    setAccessToken('old');
    fakeBackend({
      '/me': [{ status: 401, body: { code: 'INVALID_TOKEN' } }],
      '/auth/refresh': [{ status: 401, body: { code: 'INVALID_REFRESH_TOKEN' } }],
    });
    const listener = vi.fn();
    const unsubscribe = onSessionChange(listener);
    await expect(request('/me')).rejects.toMatchObject({ status: 401, code: 'INVALID_TOKEN' });
    expect(listener).toHaveBeenCalledWith(false);
    unsubscribe();
  });

  it('ends the session when the account was blocked (403 ACCOUNT_BLOCKED on refresh)', async () => {
    setAccessToken('old');
    fakeBackend({
      '/me': [{ status: 401, body: { code: 'INVALID_TOKEN' } }],
      '/auth/refresh': [{ status: 403, body: { code: 'ACCOUNT_BLOCKED' } }],
    });
    const listener = vi.fn();
    const unsubscribe = onSessionChange(listener);
    await expect(request('/me')).rejects.toMatchObject({ status: 401 });
    expect(listener).toHaveBeenCalledWith(false);
    expect(hasAccessToken()).toBe(false);
    unsubscribe();
  });

  it('keeps the session when the refresh fails for a temporary reason (429, 5xx, network)', async () => {
    setAccessToken('old');
    fakeBackend({
      '/me': [{ status: 401, body: { code: 'INVALID_TOKEN' } }, { status: 200, body: { id: 'u' } }],
      '/auth/refresh': [{ status: 429, body: { code: 'RATE_LIMITED' } }],
    });
    const listener = vi.fn();
    const unsubscribe = onSessionChange(listener);
    await expect(request('/me')).rejects.toMatchObject({ status: 401 });
    expect(listener).not.toHaveBeenCalled();
    expect(hasAccessToken()).toBe(true);
    unsubscribe();
  });

  it('turns Problem Details into ApiError and network failures into NETWORK_ERROR', async () => {
    fakeBackend({
      '/bookings': [{ status: 409, body: { code: 'SEAT_NOT_AVAILABLE', detail: 'Seat 5 is not available' } }],
    });
    await expect(request('/bookings', { method: 'POST', body: {} })).rejects.toMatchObject({
      status: 409,
      code: 'SEAT_NOT_AVAILABLE',
    });
    vi.stubGlobal('fetch', vi.fn(async () => Promise.reject(new TypeError('Failed to fetch'))));
    const error = await request('/x').catch((caught: unknown) => caught);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).code).toBe('NETWORK_ERROR');
  });

  it('does not refresh calls made without a session', async () => {
    const calls = fakeBackend({ '/events/1': [{ status: 401 }] });
    await expect(request('/events/1')).rejects.toMatchObject({ status: 401 });
    expect(calls).toHaveLength(1);
  });
  it('throws away a refresh that finished after a newer login (token generation)', async () => {
    setAccessToken('old');
    let answerRefresh: (response: Response) => void = () => undefined;
    const seen: (string | undefined)[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit) => {
        if (url.endsWith('/auth/refresh')) {
          return new Promise<Response>((resolve) => (answerRefresh = resolve));
        }
        seen.push((init.headers as Record<string, string>).Authorization);
        return new Response(JSON.stringify({ id: 1 }), { status: 200 });
      }),
    );
    const refresh = refreshSession();
    setAccessToken('from-login'); // the visitor logged in while the refresh was running
    answerRefresh(new Response(JSON.stringify({ accessToken: 'stale', expiresIn: 900 }), { status: 200 }));
    await expect(refresh).resolves.toBe(true);
    await request('/me');
    expect(seen).toEqual(['Bearer from-login']);
  });

  it('a failed refresh from an older generation does not end the newer session', async () => {
    setAccessToken('old');
    let answerRefresh: (response: Response) => void = () => undefined;
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Promise<Response>((resolve) => (answerRefresh = resolve))),
    );
    const listener = vi.fn();
    const unsubscribe = onSessionChange(listener);
    const refresh = refreshSession();
    setAccessToken('from-login');
    answerRefresh(new Response(JSON.stringify({ code: 'INVALID_REFRESH_TOKEN' }), { status: 401 }));
    await refresh;
    expect(hasAccessToken()).toBe(true);
    expect(listener).not.toHaveBeenCalled();
    unsubscribe();
  });

  it('repeats a 401 call with the token that replaced its own instead of refreshing again', async () => {
    setAccessToken('old');
    const calls: { path: string; auth?: string }[] = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (url: string, init: RequestInit) => {
        const auth = (init.headers as Record<string, string>).Authorization;
        calls.push({ path: url.replace('/api', ''), auth });
        if (auth === 'Bearer old') {
          setAccessToken('newer'); // another call refreshed while this one was on its way
          return new Response(JSON.stringify({ code: 'INVALID_TOKEN' }), { status: 401 });
        }
        return new Response(JSON.stringify({ ok: true }), { status: 200 });
      }),
    );
    await expect(request('/bookings')).resolves.toEqual({ ok: true });
    expect(calls).toEqual([
      { path: '/bookings', auth: 'Bearer old' },
      { path: '/bookings', auth: 'Bearer newer' },
    ]);
  });

  it('turns an empty or malformed 2xx body into UNEXPECTED_RESPONSE', async () => {
    fakeBackend({
      '/bookings/1': [{ status: 200 }, { status: 200, body: { id: 'x' } }],
      '/auth/refresh': [{ status: 200, body: { expiresIn: 900 } }],
    });
    await expect(request('/bookings/1', { guard: isBookingDto })).rejects.toMatchObject({ code: 'UNEXPECTED_RESPONSE' });
    await expect(request('/bookings/1', { guard: isBookingDto })).rejects.toMatchObject({ code: 'UNEXPECTED_RESPONSE' });
    setAccessToken('old');
    await expect(refreshSession()).resolves.toBe(false); // a refresh answer without a token keeps the session as it is
    expect(hasAccessToken()).toBe(true);
  });
});
