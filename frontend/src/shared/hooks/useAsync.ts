import { useCallback, useEffect, useMemo, useState } from 'react';

export type AsyncState<T> =
  | { status: 'loading' }
  | { status: 'error'; error: Error }
  | { status: 'success'; data: T };

/**
 * Runs an async loader and tracks loading / error / success; {@code retry} loads again.
 * The loader must be stable (useCallback): a new loader means a new request.
 * A result is shown only for the request that produced it, so a slow old answer never replaces a newer one.
 */
export function useAsync<T>(loader: () => Promise<T>): AsyncState<T> & { retry: () => void } {
  const [attempt, setAttempt] = useState(0);
  const request = useMemo(() => ({ loader, attempt }), [loader, attempt]);
  const [result, setResult] = useState<{ request: typeof request; state: AsyncState<T> } | null>(null);

  useEffect(() => {
    let cancelled = false;
    request.loader().then(
      (data) => !cancelled && setResult({ request, state: { status: 'success', data } }),
      (error: unknown) =>
        !cancelled &&
        setResult({
          request,
          state: { status: 'error', error: error instanceof Error ? error : new Error(String(error)) },
        }),
    );
    return () => {
      cancelled = true;
    };
  }, [request]);

  const retry = useCallback(() => setAttempt((value) => value + 1), []);
  const state: AsyncState<T> = result?.request === request ? result.state : { status: 'loading' };
  return { ...state, retry };
}
