export const LOCALES = ['uz', 'ru', 'en'] as const;
export type Locale = (typeof LOCALES)[number];

/** Text in all three languages. */
export type LocalizedText = Record<Locale, string>;

export const CATEGORIES = ['concert', 'festival', 'conference', 'theatre', 'sport'] as const;
export type Category = (typeof CATEGORIES)[number];

/**
 * Same fields as the backend EventResponse (GET /api/events) plus demo-only presentation fields.
 * Money is always an integer in tiyin (1 so'm = 100 tiyin), time is an ISO-8601 UTC string.
 */
export interface DemoEvent {
  id: number;
  title: string;
  description: LocalizedText;
  venue: string;
  startsAt: string;
  status: 'PUBLISHED';
  /* demo-only fields (not in the backend yet) */
  city: LocalizedText;
  category: Category;
  minPriceMinor: number;
  durationMinutes: number;
  /** Colours of the generated poster and 3D accents. */
  palette: readonly [string, string, string];
  /** Hall layout used to generate the seat map. */
  hall: HallLayout;
}

export interface HallLayout {
  rows: number;
  seatsPerRow: number;
  /** Price of a seat in each zone, tiyin. Zones go from the stage backwards. */
  zones: readonly SeatZone[];
}

export interface SeatZone {
  id: 'vip' | 'parterre' | 'balcony';
  rows: number;
  priceMinor: number;
}

/** Same as backend SeatResponse.status: SOLD and HELD seats cannot be booked. */
export type SeatStatus = 'AVAILABLE' | 'HELD' | 'SOLD';

export interface Seat {
  id: number;
  eventId: number;
  rowLabel: string;
  seatNumber: number;
  priceMinor: number;
  currency: 'UZS';
  status: SeatStatus;
  zone: SeatZone['id'];
}
