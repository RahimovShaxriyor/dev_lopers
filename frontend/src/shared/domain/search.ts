import type { EventDto } from '../../api/types';

/** Case-insensitive search in the title and the venue; nearest events first. */
export function filterEvents(events: readonly EventDto[], text: string): EventDto[] {
  const needle = text.trim().toLocaleLowerCase();
  return events
    .filter((event) => !needle || `${event.title} ${event.venue}`.toLocaleLowerCase().includes(needle))
    .sort((a, b) => a.startsAt.localeCompare(b.startsAt));
}

/**
 * What the site offers: PUBLISHED events that have not started yet (the API also returns cancelled ones without a
 * status filter, and a published event stays PUBLISHED for a while after its start until the completion job runs).
 */
export function upcomingEvents(events: readonly EventDto[], now: number = Date.now()): EventDto[] {
  return events.filter((event) => event.status === 'PUBLISHED' && Date.parse(event.startsAt) > now);
}
