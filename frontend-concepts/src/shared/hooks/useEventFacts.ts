import { formatDate, formatMoney, formatTime, splitDuration } from '../domain/format';
import { useI18n, type I18n } from '../i18n/context';
import type { DemoEvent } from '../types';

/** Ready-to-show texts about an event in the current language. */
/** "2 h 30 min", or just "2 h" / "45 min" when the other part is zero. */
export function formatDuration(totalMinutes: number, t: I18n['t']): string {
  const { hours, minutes } = splitDuration(totalMinutes);
  if (minutes === 0) {
    return t('event.durationHours', { hours });
  }
  return hours === 0 ? t('event.durationMinutes', { minutes }) : t('event.durationValue', { hours, minutes });
}

export function useEventFacts(event: DemoEvent) {
  const { t, locale } = useI18n();
  return {
    date: formatDate(event.startsAt, locale),
    time: formatTime(event.startsAt, locale),
    place: `${event.venue}, ${event.city[locale]}`,
    duration: formatDuration(event.durationMinutes, t),
    priceFrom: t('event.from', { price: formatMoney(event.minPriceMinor, locale) }),
    description: event.description[locale],
    zones: event.hall.zones.map((zone) => ({
      id: zone.id,
      name: t(`zone.${zone.id}`),
      price: formatMoney(zone.priceMinor, locale),
    })),
  };
}
