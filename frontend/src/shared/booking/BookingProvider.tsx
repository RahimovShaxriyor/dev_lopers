import { useCallback, useMemo, useState, type ReactNode } from 'react';
import { readStorage, writeStorage } from '../storage';
import { SELECTION_KEY as STORAGE_KEY } from './checkoutStore';
import { BookingContext, type Booking } from './context';

interface StoredSelection {
  eventId: number;
  seatIds: number[];
}

function load(): StoredSelection | null {
  const raw = readStorage(() => sessionStorage, STORAGE_KEY);
  if (!raw) {
    return null;
  }
  try {
    const value: unknown = JSON.parse(raw);
    return isSelection(value) ? value : null;
  } catch {
    return null;
  }
}

/** The stored value may be old or edited by hand: use it only if it has the expected shape. */
function isSelection(value: unknown): value is StoredSelection {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  return (
    Number.isInteger(candidate.eventId) &&
    Array.isArray(candidate.seatIds) &&
    candidate.seatIds.every((id) => Number.isInteger(id))
  );
}

/**
 * Keeps the seats chosen for one event between the seat map and checkout (also after a page reload,
 * in sessionStorage). Choosing seats for another event starts a new selection.
 */
export function BookingProvider({ children }: { children: ReactNode }) {
  const [selection, setSelection] = useState<StoredSelection | null>(load);

  const save = useCallback((next: StoredSelection | null) => {
    writeStorage(() => sessionStorage, STORAGE_KEY, next ? JSON.stringify(next) : null);
    setSelection(next);
  }, []);

  const value = useMemo<Booking>(
    () => ({
      seatIdsFor: (eventId) => (selection?.eventId === eventId ? selection.seatIds : []),
      setSeatIds: (eventId, seatIds) => save({ eventId, seatIds }),
      clear: () => save(null),
    }),
    [selection, save],
  );

  return <BookingContext.Provider value={value}>{children}</BookingContext.Provider>;
}
