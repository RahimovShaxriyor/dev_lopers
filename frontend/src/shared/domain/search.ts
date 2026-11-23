import type { EventDto } from '../../api/types';

/** Case-insensitive search in the title and the venue; nearest events first. */
export function filterEvents(events: readonly EventDto[], text: string): EventDto[] {
  const needle = text.trim().toLocaleLowerCase();
  return events
    .filter((event) => !needle || `${event.title} ${event.venue}`.toLocaleLowerCase().includes(needle))
    .sort((a, b) => a.startsAt.localeCompare(b.startsAt));
}
