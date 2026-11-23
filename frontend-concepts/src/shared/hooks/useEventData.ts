import { useCallback, useMemo, useState } from 'react';
import { useParams } from 'react-router';
import { eventRepository } from '../data/eventRepository';
import { EMPTY_QUERY, filterEvents, type EventQuery } from '../domain/search';
import { useI18n } from '../i18n/context';
import { useAsync } from './useAsync';

/** All events + search state for a home page. */
export function useEventSearch() {
  const { locale } = useI18n();
  const events = useAsync(eventRepository.listEvents);
  const [query, setQuery] = useState<EventQuery>(EMPTY_QUERY);

  const results = useMemo(
    () => (events.status === 'success' ? filterEvents(events.data, query, locale) : []),
    [events, query, locale],
  );

  return {
    events,
    query,
    results,
    setText: (text: string) => setQuery((current) => ({ ...current, text })),
    setCategory: (category: EventQuery['category']) => setQuery((current) => ({ ...current, category })),
    reset: () => setQuery(EMPTY_QUERY),
  };
}

/** Event id from the route (/concept/:concept/event/:eventId). NaN for an invalid id. */
export function useEventId(): number {
  const { eventId } = useParams();
  return Number(eventId);
}

export function useEvent(eventId: number) {
  const loader = useCallback(() => eventRepository.getEvent(eventId), [eventId]);
  return useAsync(loader);
}

export function useSeats(eventId: number) {
  const loader = useCallback(() => eventRepository.getSeats(eventId), [eventId]);
  return useAsync(loader);
}
