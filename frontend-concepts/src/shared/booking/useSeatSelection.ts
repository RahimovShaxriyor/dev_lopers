import { useMemo, useState } from 'react';
import { MAX_SEATS_PER_ORDER, toggleSeat, totalPrice } from '../domain/seating';
import { useI18n } from '../i18n/context';
import type { Seat } from '../types';
import { useBooking } from './context';

/** Seat map state shared by all concepts: what is selected, the total and the last rule violation. */
export function useSeatSelection(eventId: number, seats: readonly Seat[]) {
  const { t } = useI18n();
  const booking = useBooking();
  const selectedIds = booking.seatIdsFor(eventId);
  const [message, setMessage] = useState<string | null>(null);

  const selectedSeats = useMemo(
    () => seats.filter((seat) => selectedIds.includes(seat.id)),
    [seats, selectedIds],
  );

  const toggle = (seat: Seat) => {
    const result = toggleSeat(selectedIds, seat);
    if (result.ok) {
      booking.setSeatIds(eventId, result.selected);
      setMessage(null);
    } else {
      setMessage(
        result.reason === 'LIMIT' ? t('seats.limit', { max: MAX_SEATS_PER_ORDER }) : t('seats.unavailable'),
      );
    }
  };

  return {
    selectedIds,
    selectedSeats,
    total: totalPrice(selectedSeats),
    message,
    toggle,
    isSelected: (seat: Seat) => selectedIds.includes(seat.id),
  };
}
