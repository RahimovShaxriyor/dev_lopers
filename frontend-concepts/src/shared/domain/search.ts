import type { Category, DemoEvent, Locale } from '../types';

export interface EventQuery {
  text: string;
  category: Category | 'all';
}

export const EMPTY_QUERY: EventQuery = { text: '', category: 'all' };

/** Case-insensitive search in title, venue and city (in the current language), plus a category filter. */
export function filterEvents(events: readonly DemoEvent[], query: EventQuery, locale: Locale): DemoEvent[] {
  const text = query.text.trim().toLocaleLowerCase();
  return events
    .filter((event) => query.category === 'all' || event.category === query.category)
    .filter((event) => {
      if (!text) {
        return true;
      }
      const haystack = `${event.title} ${event.venue} ${event.city[locale]}`.toLocaleLowerCase();
      return haystack.includes(text);
    })
    .sort((a, b) => a.startsAt.localeCompare(b.startsAt));
}
