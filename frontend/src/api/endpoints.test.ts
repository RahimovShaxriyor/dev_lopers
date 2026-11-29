import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from './ApiError';
import { api, eventsQuery, SEAT_SUMMARY_MAX_EVENTS } from './endpoints';
import { isEventDto, isSeatSummaryDto } from './guards';

const EVENT = {
  id: 1,
  title: 'Techno Night',
  description: null,
  venue: 'Club',
  startsAt: '2027-01-20T17:00:00Z',
  status: 'PUBLISHED',
};

/** Answers every call with {@code body} and remembers the requested paths. */
function stubFetch(body: unknown, status = 200) {
  const paths: string[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string) => {
      paths.push(url.replace('/api', ''));
      return new Response(JSON.stringify(body), { status });
    }),
  );
  return paths;
}

describe('catalogue API', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('puts only the given filters into the query', () => {
    expect(eventsQuery({})).toBe('page=0&size=20');
    expect(
      eventsQuery({
        categories: ['CLUB', 'JAZZ'],
        from: '2027-01-01T00:00:00Z',
        to: '2027-02-01T00:00:00Z',
        city: ' Tashkent ',
        q: ' DJ & co ',
        upcoming: true,
        size: 100,
      }),
    ).toBe(
      'category=CLUB%2CJAZZ&from=2027-01-01T00%3A00%3A00Z&to=2027-02-01T00%3A00%3A00Z&city=Tashkent&q=DJ+%26+co&upcoming=true&page=0&size=100',
    );
    expect(eventsQuery({ categories: [], q: '   ', upcoming: false })).toBe('page=0&size=20');
  });

  it('accepts events from an older backend without the poster fields, but not wrong ones', () => {
    expect(isEventDto(EVENT)).toBe(true);
    expect(
      isEventDto({ ...EVENT, imageUrl: null, category: 'CLUB', lineup: ['DJ One'], ageLimit: 18, city: 'Tashkent', tags: [] }),
    ).toBe(true);
    // a genre added by a newer backend does not break the page
    expect(isEventDto({ ...EVENT, category: 'THEATRE' })).toBe(true);
    expect(isEventDto({ ...EVENT, category: 42 })).toBe(false);
    expect(isEventDto({ ...EVENT, lineup: 'DJ One' })).toBe(false);
    expect(isEventDto({ ...EVENT, ageLimit: 1.5 })).toBe(false);
    expect(isEventDto({ ...EVENT, status: undefined })).toBe(false);
  });

  it('checks the seat summary: prices may be null, counts may not', () => {
    const soldOut = {
      eventId: 2,
      minPriceMinor: 50_000_000,
      maxPriceMinor: 50_000_000,
      minAvailablePriceMinor: null,
      currency: 'UZS',
      totalSeats: 1,
      availableSeats: 0,
    };
    expect(isSeatSummaryDto(soldOut)).toBe(true);
    expect(isSeatSummaryDto({ ...soldOut, minPriceMinor: null, maxPriceMinor: null, currency: null })).toBe(true);
    expect(isSeatSummaryDto({ ...soldOut, availableSeats: null })).toBe(false);
    expect(isSeatSummaryDto({ ...soldOut, minPriceMinor: 10.5 })).toBe(false);
  });

  it('asks for the summary of a page in one call, without duplicates', async () => {
    const paths = stubFetch([]);
    await expect(api.seatSummary([3, 1, 3])).resolves.toEqual([]);
    expect(paths).toEqual(['/seats/summary?eventIds=3,1']);

    await expect(api.seatSummary([])).resolves.toEqual([]);
    expect(paths).toHaveLength(1);
    const tooMany = Array.from({ length: SEAT_SUMMARY_MAX_EVENTS + 1 }, (_, i) => i + 1);
    await expect(api.seatSummary(tooMany)).rejects.toBeInstanceOf(RangeError);
  });

  it('turns a catalogue page of the wrong shape into an ApiError', async () => {
    stubFetch({ items: [{ ...EVENT, lineup: 'DJ One' }], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    await expect(api.findEvents({ upcoming: true })).rejects.toBeInstanceOf(ApiError);
  });
});
