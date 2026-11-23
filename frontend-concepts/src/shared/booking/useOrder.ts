import { useMemo } from 'react';
import { totalPrice } from '../domain/seating';
import type { Seat } from '../types';
import { useBooking } from './context';

/** Seats of the current order (from the seat page) and their total, for checkout. */
export function useOrder(eventId: number, seats: readonly Seat[]) {
  const booking = useBooking();
  const ids = booking.seatIdsFor(eventId);
  const orderSeats = useMemo(() => seats.filter((seat) => ids.includes(seat.id)), [seats, ids]);
  return { seats: orderSeats, seatIds: ids, total: totalPrice(orderSeats) };
}
