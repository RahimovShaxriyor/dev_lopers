import { Link } from 'react-router';
import { useSeatSelection } from '../../shared/booking/useSeatSelection';
import { formatMoney } from '../../shared/domain/format';
import { groupByRow, MAX_SEATS_PER_ORDER, seatLabel } from '../../shared/domain/seating';
import { useEvent, useEventId, useSeats } from '../../shared/hooks/useEventData';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent, Seat } from '../../shared/types';
import { seatAriaLabel } from '../../shared/ui/seatLabel';
import styles from './Luxury.module.css';
import { LuxuryError, LuxuryLoading } from './LuxuryStates';
import { luxuryPaths } from './paths';

export function LuxurySeatsPage() {
  const eventId = useEventId();
  const event = useEvent(eventId);
  const seats = useSeats(eventId);
  const failed = event.status === 'error' ? event : seats.status === 'error' ? seats : null;
  return (
    <div className={styles.page}>
      {failed && failed.status === 'error' && <LuxuryError error={failed.error} retry={failed.retry} />}
      {!failed && (event.status === 'loading' || seats.status === 'loading') && <LuxuryLoading lines={5} />}
      {event.status === 'success' && seats.status === 'success' && <Picker event={event.data} seats={seats.data} />}
    </div>
  );
}

/** Rows bend like in a real hall: seats further from the centre sit a little lower. */
function curveOffset(index: number, count: number): number {
  const centre = (count - 1) / 2;
  return ((index - centre) / centre) ** 2 * 14;
}

function Picker({ event, seats }: { event: DemoEvent; seats: Seat[] }) {
  const i18n = useI18n();
  const { t, locale } = i18n;
  const selection = useSeatSelection(event.id, seats);
  const rows = [...groupByRow(seats)];

  return (
    <div className={styles.seatsPage}>
      <Link to={luxuryPaths.event(event.id)} className={styles.back}>
        ← {t('seats.back')}
      </Link>
      <h1 className={styles.pageTitle}>{event.title}</h1>
      <p className={styles.meta}>{t('seats.hint', { max: MAX_SEATS_PER_ORDER })}</p>

      <ul className={styles.legend}>
        <li>
          <span className={styles.seat} data-state="free" aria-hidden="true" /> {t('seats.available')}
        </li>
        <li>
          <span className={styles.seat} data-state="taken" aria-hidden="true" /> {t('seats.taken')}
        </li>
        <li>
          <span className={styles.seat} data-state="selected" aria-hidden="true" /> {t('seats.selected')}
        </li>
        {event.hall.zones.map((zone) => (
          <li key={zone.id}>
            <span className={styles.zoneSwatch} data-zone={zone.id} aria-hidden="true" />
            {t(`zone.${zone.id}`)} · {formatMoney(zone.priceMinor, locale)}
          </li>
        ))}
      </ul>

      <div className={styles.hallScroll}>
        <div className={styles.hall}>
          <div className={styles.stage}>{t('seats.stage')}</div>
          {rows.map(([row, rowSeats]) => (
            <div key={row} className={styles.seatRow} role="group" aria-label={t('seats.row', { row })}>
              <span className={styles.rowLabel} aria-hidden="true">
                {row}
              </span>
              {rowSeats.map((seat, index) => {
                const selected = selection.isSelected(seat);
                return (
                  <button
                    key={seat.id}
                    type="button"
                    className={styles.seat}
                    style={{ transform: `translateY(${curveOffset(index, rowSeats.length)}px)` }}
                    data-zone={seat.zone}
                    data-state={selected ? 'selected' : seat.status === 'AVAILABLE' ? 'free' : 'taken'}
                    aria-pressed={selected}
                    aria-disabled={seat.status !== 'AVAILABLE' && !selected}
                    aria-label={seatAriaLabel(seat, selected, i18n)}
                    onClick={() => selection.toggle(seat)}
                  />
                );
              })}
              <span className={styles.rowLabel} aria-hidden="true">
                {row}
              </span>
            </div>
          ))}
        </div>
      </div>
      <p className={styles.notice} role="status" aria-live="polite">
        {selection.message}
      </p>

      {/* one bar with everything needed to continue: minimum actions */}
      <div className={styles.orderBar} aria-label={t('checkout.summary')} role="region">
        <div className={styles.orderSeats}>
          {selection.selectedSeats.length === 0 ? (
            <span className={styles.meta}>{t('seats.none')}</span>
          ) : (
            selection.selectedSeats.map((seat) => (
              <button
                key={seat.id}
                type="button"
                className={styles.seatChip}
                aria-label={t('seats.remove', { seat: seatLabel(seat) })}
                onClick={() => selection.toggle(seat)}
              >
                {seatLabel(seat)} <span aria-hidden="true">×</span>
              </button>
            ))
          )}
        </div>
        <div className={styles.orderTotal}>
          <span className={styles.meta}>{t('seats.total')}</span>
          <strong>{formatMoney(selection.total, locale)}</strong>
        </div>
        {selection.selectedSeats.length > 0 ? (
          <Link to={luxuryPaths.checkout(event.id)} className={styles.button}>
            {t('seats.continue')} <span aria-hidden="true">→</span>
          </Link>
        ) : (
          <button type="button" className={styles.button} disabled>
            {t('seats.continue')}
          </button>
        )}
      </div>
    </div>
  );
}
