import type { EventDto } from '../../api/types';
import { formatDate, formatTime } from '../domain/format';
import { paletteFor } from '../domain/palette';
import { useI18n } from '../i18n/context';

/** Ready-to-show texts about an event in the current language. */
export function useEventFacts(event: EventDto) {
  const { locale } = useI18n();
  return {
    date: formatDate(event.startsAt, locale),
    time: formatTime(event.startsAt, locale),
    venue: event.venue,
    description: event.description ?? '',
    palette: paletteFor(event.id),
  };
}
