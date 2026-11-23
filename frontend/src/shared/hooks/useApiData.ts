import { useCallback } from 'react';
import { useParams } from 'react-router';
import { api } from '../../api/endpoints';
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
