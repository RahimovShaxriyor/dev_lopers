import { seatLabel } from '../domain/seating';
import { formatMoney } from '../domain/format';
import type { I18n } from '../i18n/context';
import type { Seat } from '../types';

/** Screen-reader label of a seat button: "Row B, seat 7, 250 000 so'm, selected". */
export function seatAriaLabel(seat: Seat, selected: boolean, { t, locale }: I18n): string {
  const parts = [t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber }), formatMoney(seat.priceMinor, locale)];
  if (selected) {
    parts.push(t('seats.seatStatusSelected'));
  } else if (seat.status !== 'AVAILABLE') {
    parts.push(t('seats.seatStatusTaken'));
  }
  return parts.join(', ');
}

export { seatLabel };
