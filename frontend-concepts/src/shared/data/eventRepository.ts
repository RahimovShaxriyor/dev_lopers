import { buildSeatMap } from '../domain/seating';
import type { DemoEvent, Seat } from '../types';
import { DEMO_EVENTS } from './events';

/**
 * Demo stand-in for the backend API (GET /api/events, /api/events/{id}, /api/seats?eventId=).
 * It answers after a short delay so that loading states are visible, and can simulate a failure:
 * add ?demoError=1 to the page address to see the error state.
 */
const LATENCY_MS = 350;

export class EventNotFoundError extends Error {
  constructor(id: number) {
    super(`Event ${id} not found`);
    this.name = 'EventNotFoundError';
  }
}

export const eventRepository = {
  listEvents(): Promise<readonly DemoEvent[]> {
    return respond(() => DEMO_EVENTS);
  },

  getEvent(id: number): Promise<DemoEvent> {
    return respond(() => findEvent(id));
  },

  getSeats(eventId: number): Promise<Seat[]> {
    return respond(() => buildSeatMap(findEvent(eventId)));
  },
};

/** Synchronous lookup for pages that already have the data (for example checkout after seat selection). */
export function findEvent(id: number): DemoEvent {
  const event = DEMO_EVENTS.find((candidate) => candidate.id === id);
  if (!event) {
    throw new EventNotFoundError(id);
  }
  return event;
}

function respond<T>(produce: () => T): Promise<T> {
  return new Promise((resolve, reject) => {
    setTimeout(() => {
      if (new URLSearchParams(window.location.search).has('demoError')) {
        reject(new Error('Simulated network error (?demoError)'));
        return;
      }
      try {
        resolve(produce());
      } catch (error) {
        reject(error);
      }
    }, LATENCY_MS);
  });
}
