export const LOCALES = ['uz', 'ru', 'en'] as const;
export type Locale = (typeof LOCALES)[number];

/** Price group of seats: the backend has no zones, so seats are grouped by price (most expensive first). */
export interface PriceTier {
  priceMinor: number;
  /** 0 = most expensive tier. Used for colours in the seat map. */
  rank: number;
}
