import { ApiError } from './ApiError';
import { isTokenDto } from './guards';

/**
 * The only place that talks HTTP to the backend.
 * <ul>
 *   <li>All calls go to /api on the same origin (nginx or the Vite dev server forwards them to the gateway).</li>
 *   <li>The access token lives only in memory. The refresh token is an HttpOnly cookie set by
 *       identity-service: JavaScript never sees it (header X-Refresh-Mode: cookie).</li>
 *   <li>If an authenticated call gets 401, the session is refreshed once and the call is repeated.
 *       Parallel calls share one refresh request.</li>
 *   <li>Every change of the token (login, logout, refresh, password change) starts a new <i>generation</i>.
 *       A refresh that started in an older generation never overwrites a newer token, and a call whose token was
 *       already replaced while it ran is just repeated with the new token instead of refreshing again.</li>
 * </ul>
 */
const API_BASE = '/api';
export const REFRESH_MODE_HEADER = { 'X-Refresh-Mode': 'cookie' } as const;
const TIMEOUT_MS = 20_000;
/** Payments and refunds wait for the provider and other services: the gateway allows them up to 50 s. */
export const SLOW_TIMEOUT_MS = 55_000;

let accessToken: string | null = null;
let tokenGeneration = 0;
let refreshing: Promise<boolean> | null = null;
/** Server time minus device time, from the Date header: hold timers must not trust the device clock. */
let serverClockOffsetMs = 0;

/** "Now" by the server's clock (accurate to about a second). */
export function serverNow(): number {
  return Date.now() + serverClockOffsetMs;
}
const sessionListeners = new Set<(signedIn: boolean) => void>();

export function setAccessToken(token: string | null) {
  accessToken = token;
  tokenGeneration += 1;
}

export function hasAccessToken(): boolean {
  return accessToken !== null;
}

/** Called when the session ends by itself (refresh failed): the UI shows "logged out". */
export function onSessionChange(listener: (signedIn: boolean) => void): () => void {
  sessionListeners.add(listener);
  return () => sessionListeners.delete(listener);
}

/** Checks the shape of a successful answer; a wrong or empty body becomes an ApiError instead of a crash later. */
export type Guard<T> = (value: unknown) => value is T;

export interface RequestOptions<T = unknown> {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
  /** Default true: send the access token and refresh it on 401. */
  auth?: boolean;
  signal?: AbortSignal;
  /** Default 20 s; payments and refunds use SLOW_TIMEOUT_MS. */
  timeoutMs?: number;
  /** Checks the body of a 2xx answer. Without it any non-empty JSON body is accepted. */
  guard?: Guard<T>;
}

export async function request<T>(path: string, options: RequestOptions<T> = {}): Promise<T> {
  const auth = options.auth ?? true;
  const usedToken = auth ? accessToken : null;
  const response = await send(path, options, usedToken);
  if (response.status === 401 && usedToken !== null && accessToken !== null) {
    if (accessToken !== usedToken) {
      // another call already refreshed (or the visitor logged in again) while this one ran: just repeat it
      return parse(await send(path, options, accessToken), options.guard);
    }
    // a refresh that started before the current token cannot renew it: then one more, own refresh
    if ((await refreshSession()) && (accessToken !== usedToken || (await refreshSession()))) {
      return parse(await send(path, options, accessToken), options.guard);
    }
  }
  return parse(response, options.guard);
}

/**
 * Uses the refresh cookie to get a new access token. Returns false if that did not work.
 * Only a real "no valid session" answer ends the session (401, or 403 ACCOUNT_BLOCKED: the account was blocked);
 * a network error, 429 or 5xx keeps it, so a short outage does not log the visitor out in the middle of a purchase.
 * If the token changed while the refresh ran (login, logout, password change), its result is thrown away.
 */
export function refreshSession(): Promise<boolean> {
  refreshing ??= (async () => {
    const generation = tokenGeneration;
    try {
      const tokens = await request('/auth/refresh', {
        method: 'POST',
        headers: REFRESH_MODE_HEADER,
        auth: false,
        guard: isTokenDto,
      });
      if (generation !== tokenGeneration) {
        return accessToken !== null; // a newer login (or a logout) wins
      }
      setAccessToken(tokens.accessToken);
      return true;
    } catch (error) {
      if (
        generation === tokenGeneration &&
        error instanceof ApiError &&
        (error.status === 401 || error.code === 'ACCOUNT_BLOCKED')
      ) {
        const hadSession = accessToken !== null;
        setAccessToken(null);
        if (hadSession) {
          sessionListeners.forEach((listener) => listener(false));
        }
      }
      return false;
    } finally {
      refreshing = null;
    }
  })();
  return refreshing;
}

async function send(path: string, options: Omit<RequestOptions, 'guard'>, token: string | null): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers };
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  const timeout = AbortSignal.timeout(options.timeoutMs ?? TIMEOUT_MS);
  try {
    return await fetch(API_BASE + path, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      credentials: 'same-origin',
      signal: options.signal ? AbortSignal.any([options.signal, timeout]) : timeout,
    });
  } catch (error) {
    if (options.signal?.aborted) {
      throw error;
    }
    throw ApiError.network();
  }
}

async function parse<T>(response: Response, guard: Guard<T> | undefined): Promise<T> {
  const serverDate = Date.parse(response.headers.get('Date') ?? '');
  if (!Number.isNaN(serverDate)) {
    serverClockOffsetMs = serverDate - Date.now();
  }
  if (response.status === 204) {
    return undefined as T;
  }
  const text = await response.text();
  const data: unknown = text ? safeJson(text) : null;
  if (response.ok) {
    // a 2xx without the expected body (empty, not JSON, wrong shape) is an error, not "undefined" for the screens
    if (data === null || (guard && !guard(data))) {
      throw new ApiError(response.status, 'UNEXPECTED_RESPONSE', 'Unexpected response from the server');
    }
    return data as T;
  }
  const problem = (data ?? {}) as { code?: string; detail?: string; errors?: Record<string, string> };
  throw new ApiError(
    response.status,
    problem.code ?? (response.status >= 500 ? 'SERVICE_UNAVAILABLE' : 'UNEXPECTED_ERROR'),
    problem.detail ?? response.statusText,
    problem.errors ?? {},
  );
}

function safeJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}
