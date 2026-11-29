import { useCallback } from 'react';
import { useParams } from 'react-router';
import { api, SEAT_SUMMARY_MAX_EVENTS } from '../../api/endpoints';
import { useAsync } from './useAsync';

/** Event id from the route (/events/:eventId). NaN for an invalid id: the API then answers 404/400. */
export function useEventId(): number {
  const { eventId } = useParams();
  return Number(eventId);
}

export function useEvents() {
  const loader = useCallback(() => api.events().then((page) => page.items), []);
  return useAsync(loader);
}

export function useEvent(eventId: number) {
  const loader = useCallback(() => api.event(eventId), [eventId]);
  return useAsync(loader);
}

export function useSeats(eventId: number) {
  const loader = useCallback(() => api.seats(eventId), [eventId]);
  return useAsync(loader);
}

/** Prices and free seats of the given events in one call (the first SEAT_SUMMARY_MAX_EVENTS ids). */
export function useSeatSummaries(eventIds: readonly number[]) {
  // a string key: a new array with the same ids does not load again
  const key = eventIds.slice(0, SEAT_SUMMARY_MAX_EVENTS).join(',');
  const loader = useCallback(() => api.seatSummary(key ? key.split(',').map(Number) : []), [key]);
  return useAsync(loader);
}
