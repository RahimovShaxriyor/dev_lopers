import type { SeatDto } from '../../api/types';
import { formatMoney } from '../domain/format';
import type { I18n } from '../i18n/context';

/** Screen-reader label of a seat button: "Row B, seat 7, 250 000 so'm, selected". */
export function seatAriaLabel(seat: SeatDto, selected: boolean, { t, locale }: I18n): string {
  const parts = [t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber }), formatMoney(seat.priceMinor, locale)];
  if (selected) {
    parts.push(t('seats.seatStatusSelected'));
  } else if (seat.status !== 'AVAILABLE') {
    parts.push(t('seats.seatStatusTaken'));
  }
  return parts.join(', ');
}
