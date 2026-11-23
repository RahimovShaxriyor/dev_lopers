import { createContext, useContext } from 'react';

export interface Booking {
  seatIdsFor: (eventId: number) => readonly number[];
  setSeatIds: (eventId: number, seatIds: number[]) => void;
  clear: () => void;
}

export const BookingContext = createContext<Booking | null>(null);

export function useBooking(): Booking {
  const booking = useContext(BookingContext);
  if (!booking) {
    throw new Error('useBooking must be used inside <BookingProvider>');
  }
  return booking;
}
