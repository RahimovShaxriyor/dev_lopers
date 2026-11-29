import { useEffect, useState } from 'react';
import { api } from '../../api/endpoints';
import type { EventDto } from '../../api/types';

/** Events already asked for during this visit (lists show many items of the same event). */
const cache = new Map<number, Promise<EventDto>>();

function loadEvent(id: number): Promise<EventDto> {
  let promise = cache.get(id);
  if (!promise) {
    promise = api.event(id);
    promise.catch(() => cache.delete(id)); // a failed load is tried again next time
    cache.set(id, promise);
  }
  return promise;
}

/**
 * The events of a list (titles, dates), loaded once per id. An event that cannot be loaded is just missing from
 * the map: the list still shows its item (without the title) instead of failing as a whole.
 */
export function useEventsById(ids: readonly number[]): ReadonlyMap<number, EventDto> {
  const [events, setEvents] = useState<ReadonlyMap<number, EventDto>>(() => new Map());
  const key = [...new Set(ids)].sort((a, b) => a - b).join(',');

  useEffect(() => {
    let cancelled = false;
    for (const id of key ? key.split(',').map(Number) : []) {
      loadEvent(id).then(
        (event) => !cancelled && setEvents((current) => (current.has(id) ? current : new Map(current).set(id, event))),
        () => undefined,
      );
    }
    return () => {
      cancelled = true;
    };
  }, [key]);

  return events;
}
