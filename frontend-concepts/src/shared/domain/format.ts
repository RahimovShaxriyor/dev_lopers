import type { Locale } from '../types';

/** BCP 47 tags for Intl. */
export const INTL_LOCALE: Record<Locale, string> = { uz: 'uz-Latn-UZ', ru: 'ru-RU', en: 'en-GB' };

/** All events are in Uzbekistan, so times are shown in Tashkent time whatever the visitor's time zone is. */
export const EVENT_TIME_ZONE = 'Asia/Tashkent';

const CURRENCY: Record<Locale, (amount: string) => string> = {
  uz: (amount) => `${amount} soʻm`,
  ru: (amount) => `${amount} сум`,
  en: (amount) => `UZS ${amount}`,
};

/** 15_000_000 tiyin -> "150 000 so'm". Prices are whole so'm, so the tiyin part is never shown. */
export function formatMoney(minor: number, locale: Locale): string {
  const sum = Math.trunc(minor / 100);
  const amount = new Intl.NumberFormat(INTL_LOCALE[locale], { maximumFractionDigits: 0 }).format(sum);
  return CURRENCY[locale](amount);
}

export function formatDate(iso: string, locale: Locale): string {
  return new Intl.DateTimeFormat(INTL_LOCALE[locale], {
    timeZone: EVENT_TIME_ZONE,
    day: 'numeric',
    month: 'long',
    weekday: 'short',
  }).format(new Date(iso));
}

export function formatTime(iso: string, locale: Locale): string {
  return new Intl.DateTimeFormat(INTL_LOCALE[locale], {
    timeZone: EVENT_TIME_ZONE,
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(iso));
}

/** Short day + month for compact date badges: { day: "14", month: "мар." }. */
export function dateParts(iso: string, locale: Locale): { day: string; month: string } {
  const date = new Date(iso);
  const day = new Intl.DateTimeFormat(INTL_LOCALE[locale], { timeZone: EVENT_TIME_ZONE, day: 'numeric' }).format(date);
  const month = new Intl.DateTimeFormat(INTL_LOCALE[locale], { timeZone: EVENT_TIME_ZONE, month: 'short' }).format(date);
  return { day, month };
}

/** 150 -> { hours: 2, minutes: 30 }. */
export function splitDuration(totalMinutes: number): { hours: number; minutes: number } {
  return { hours: Math.floor(totalMinutes / 60), minutes: totalMinutes % 60 };
}
