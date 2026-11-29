import { useCallback, useEffect, useRef, useState } from 'react';
import type { Page } from '../../api/types';

export type PagedList<T> =
  | { status: 'loading' }
  | { status: 'error'; error: Error }
  | {
      status: 'ready';
      items: T[];
      nextPage: number;
      totalPages: number;
      /** State of "load more": the first page stays on screen whatever happens to the next one. */
      more: { status: 'idle' } | { status: 'loading' } | { status: 'error'; error: Error };
    };

const toError = (error: unknown) => (error instanceof Error ? error : new Error(String(error)));

/**
 * A list loaded page by page ("load more"). {@code load} must be stable (useCallback). Items already shown are not
 * repeated when the list moved between two pages (newest-first lists get new items at the top).
 */
export function usePagedList<T extends { id: number | string }>(load: (page: number) => Promise<Page<T>>) {
  const [list, setList] = useState<PagedList<T>>({ status: 'loading' });
  const [attempt, setAttempt] = useState(0);
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  useEffect(() => {
    let cancelled = false;
    load(0).then(
      (page) =>
        !cancelled &&
        setList({ status: 'ready', items: page.items, nextPage: 1, totalPages: page.totalPages, more: { status: 'idle' } }),
      (error: unknown) => !cancelled && setList({ status: 'error', error: toError(error) }),
    );
    return () => {
      cancelled = true;
    };
  }, [load, attempt]);

  const retry = useCallback(() => {
    setList({ status: 'loading' });
    setAttempt((value) => value + 1);
  }, []);

  const loadMore = useCallback(() => {
    if (list.status !== 'ready' || list.more.status === 'loading' || list.nextPage >= list.totalPages) {
      return;
    }
    const pageNumber = list.nextPage;
    setList({ ...list, more: { status: 'loading' } });
    load(pageNumber).then(
      (page) =>
        alive.current &&
        setList((current) => {
          if (current.status !== 'ready') {
            return current;
          }
          const known = new Set(current.items.map((item) => item.id));
          return {
            ...current,
            items: [...current.items, ...page.items.filter((item) => !known.has(item.id))],
            nextPage: pageNumber + 1,
            totalPages: page.totalPages,
            more: { status: 'idle' },
          };
        }),
      (error: unknown) =>
        alive.current &&
        setList((current) => (current.status === 'ready' ? { ...current, more: { status: 'error', error: toError(error) } } : current)),
    );
  }, [list, load]);

  /** Puts a changed item (for example after a refund) in place of the old one. */
  const replace = useCallback((item: T) => {
    setList((current) =>
      current.status === 'ready'
        ? { ...current, items: current.items.map((existing) => (existing.id === item.id ? item : existing)) }
        : current,
    );
  }, []);

  const hasMore = list.status === 'ready' && list.nextPage < list.totalPages;
  return { list, retry, loadMore, hasMore, replace };
}
