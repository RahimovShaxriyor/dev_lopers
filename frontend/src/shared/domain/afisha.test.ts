import { describe, expect, it } from 'vitest';
import type { SeatSummaryDto } from '../../api/types';
import { cardFacts, categoryOf, eventImages } from './afisha';

const summary = (totalSeats: number, availableSeats: number, minAvailablePriceMinor: number | null = 15_000_000): SeatSummaryDto => ({
  eventId: 1,
  minPriceMinor: 15_000_000,
  maxPriceMinor: 30_000_000,
  minAvailablePriceMinor,
  currency: 'UZS',
  totalSeats,
  availableSeats,
});

describe('eventImages', () => {
  it('derives the small and cover variants of a -card.webp url', () => {
    expect(eventImages('/images/events/jazz-card.webp')).toEqual({
      card: '/images/events/jazz-card.webp',
      small: '/images/events/jazz-sm.webp',
      cover: '/images/events/jazz-cover.webp',
    });
  });
  it('uses another url as it is and treats null/empty as no picture', () => {
    expect(eventImages('https://cdn.example/x.jpg')).toEqual({ card: 'https://cdn.example/x.jpg', small: null, cover: 'https://cdn.example/x.jpg' });
    expect(eventImages(null)).toBeNull();
    expect(eventImages('  ')).toBeNull();
    expect(eventImages(undefined)).toBeNull();
  });
});

describe('categoryOf', () => {
  it('keeps a known genre and maps an unknown one to OTHER', () => {
    expect(categoryOf('JAZZ')).toBe('JAZZ');
    expect(categoryOf('OPERA')).toBe('OTHER');
    expect(categoryOf(undefined)).toBeNull();
  });
});

describe('cardFacts', () => {
  it('shows the cheapest free price and no badge when enough seats are free', () => {
    expect(cardFacts(16, summary(100, 50))).toEqual({ priceMinor: 15_000_000, currency: 'UZS', adult: false, availability: null });
  });
  it('marks 18+ from ageLimit 18', () => {
    expect(cardFacts(18, undefined).adult).toBe(true);
    expect(cardFacts(null, undefined).adult).toBe(false);
  });
  it('says few seats below 15% and sold out at zero (no price then)', () => {
    expect(cardFacts(0, summary(100, 14)).availability).toBe('FEW');
    expect(cardFacts(0, summary(100, 15)).availability).toBeNull();
    expect(cardFacts(0, summary(100, 0, null))).toMatchObject({ availability: 'SOLD_OUT', priceMinor: null });
  });
  it('shows nothing without a summary or seats', () => {
    expect(cardFacts(0, undefined)).toMatchObject({ priceMinor: null, availability: null });
    expect(cardFacts(0, summary(0, 0, null))).toMatchObject({ priceMinor: null, availability: null });
  });
});
