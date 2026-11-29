import { EVENT_CATEGORIES, type EventCategory, type SeatSummaryDto } from '../../api/types';

/** Below this share of free seats a card says "few seats left". */
export const FEW_SEATS_SHARE = 0.15;

export interface EventImages {
  /** ~800w 4:5 card picture (the imageUrl itself). */
  card: string;
  /** ~400w 4:5 picture for small screens; null when the url does not follow the "-card.webp" convention. */
  small: string | null;
  /** 16:9 ~1920w picture for the event page hero. */
  cover: string;
}

/**
 * The picture variants of an event: "/images/events/x-card.webp" also has "x-sm.webp" and "x-cover.webp".
 * Another url is used as it is everywhere. null / empty = no picture (the generated poster is shown).
 */
export function eventImages(imageUrl: string | null | undefined): EventImages | null {
  const url = imageUrl?.trim();
  if (!url) return null;
  const match = /^(.*)-card\.webp$/.exec(url);
  if (!match) return { card: url, small: null, cover: url };
  const base = match[1];
  return { card: url, small: `${base}-sm.webp`, cover: `${base}-cover.webp` };
}

/** An unknown genre from a newer backend is shown as OTHER. */
export function categoryOf(category: string | null | undefined): EventCategory | null {
  if (!category) return null;
  return (EVENT_CATEGORIES as readonly string[]).includes(category) ? (category as EventCategory) : 'OTHER';
}

export type Availability = 'FEW' | 'SOLD_OUT' | null;

export interface CardFacts {
  /** Cheapest free seat in minor units; null = unknown or nothing free. */
  priceMinor: number | null;
  currency: string | undefined;
  adult: boolean;
  availability: Availability;
}

/** Price and badges of a card. A missing summary (loading, error, no seats yet) shows no price and no seat badge. */
export function cardFacts(ageLimit: number | null | undefined, summary: SeatSummaryDto | undefined): CardFacts {
  const adult = typeof ageLimit === 'number' && ageLimit >= 18;
  if (!summary || summary.totalSeats <= 0) return { priceMinor: null, currency: undefined, adult, availability: null };
  const share = summary.availableSeats / summary.totalSeats;
  const availability: Availability = summary.availableSeats <= 0 ? 'SOLD_OUT' : share < FEW_SEATS_SHARE ? 'FEW' : null;
  return {
    priceMinor: availability === 'SOLD_OUT' ? null : summary.minAvailablePriceMinor,
    currency: summary.currency ?? undefined,
    adult,
    availability,
  };
}
