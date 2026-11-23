import { useMemo, useState } from 'react';
import { MAX_SEATS_PER_ORDER, toggleSeat, totalPrice } from '../domain/seating';
import { useI18n } from '../i18n/context';
import type { SeatDto } from '../../api/types';
import { useBooking } from './context';

const ZERO_WIDTH_SPACE = String.fromCharCode(0x200b);

/** Seat map state shared by all concepts: what is selected, the total and the last rule violation. */
export function useSeatSelection(eventId: number, seats: readonly SeatDto[]) {
  const { t } = useI18n();
  const booking = useBooking();
  const selectedIds = booking.seatIdsFor(eventId);
  // the reason is stored, not the text: the message follows a language switch
  const [problem, setProblem] = useState<{ reason: 'LIMIT' | 'UNAVAILABLE'; count: number } | null>(null);

  const selectedSeats = useMemo(
    () => seats.filter((seat) => selectedIds.includes(seat.id)),
    [seats, selectedIds],
  );

  const toggle = (seat: SeatDto) => {
    const result = toggleSeat(selectedIds, seat);
    if (result.ok) {
      booking.setSeatIds(eventId, result.selected);
      setProblem(null);
    } else {
      setProblem((current) => ({ reason: result.reason, count: (current?.count ?? 0) + 1 }));
    }
  };

  let message: string | null = null;
  if (problem) {
    const text = problem.reason === 'LIMIT' ? t('seats.limit', { max: MAX_SEATS_PER_ORDER }) : t('seats.unavailable');
    // an invisible character that alternates, so screen readers announce the same message again
    message = problem.count % 2 === 0 ? text + ZERO_WIDTH_SPACE : text;
  }

  return {
    selectedIds,
    selectedSeats,
    total: totalPrice(selectedSeats),
    message,
    toggle,
    isSelected: (seat: SeatDto) => selectedIds.includes(seat.id),
  };
}
