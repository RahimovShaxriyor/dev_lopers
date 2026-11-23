import { useCallback, useMemo, useState, type ReactNode } from 'react';
import { BookingContext, type Booking } from './context';

const STORAGE_KEY = 'chipta.demo.booking';

interface StoredSelection {
  eventId: number;
  seatIds: number[];
}

function load(): StoredSelection | null {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    return raw ? (JSON.parse(raw) as StoredSelection) : null;
  } catch {
    return null;
  }
}

/**
 * Keeps the seats chosen for one event between the seat map and checkout (also after a page reload,
 * in sessionStorage). Choosing seats for another event starts a new selection.
 */
export function BookingProvider({ children }: { children: ReactNode }) {
  const [selection, setSelection] = useState<StoredSelection | null>(load);

  const save = useCallback((next: StoredSelection | null) => {
    if (next) {
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify(next));
    } else {
      sessionStorage.removeItem(STORAGE_KEY);
    }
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
