import { Link } from 'react-router';
import { useSeatSelection } from '../../shared/booking/useSeatSelection';
import { formatMoney } from '../../shared/domain/format';
import { groupByRow, MAX_SEATS_PER_ORDER, seatLabel } from '../../shared/domain/seating';
import { useEvent, useEventId, useSeats } from '../../shared/hooks/useEventData';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent, Seat } from '../../shared/types';
import { seatAriaLabel } from '../../shared/ui/seatLabel';
import styles from './Neo.module.css';
import { NeoError, NeoLoading } from './NeoStates';
import { neoPaths } from './paths';

export function NeoSeatsPage() {
  const eventId = useEventId();
  const event = useEvent(eventId);
  const seats = useSeats(eventId);
  const failed = event.status === 'error' ? event : seats.status === 'error' ? seats : null;

  return (
    <div className={styles.page}>
      {failed && failed.status === 'error' && <NeoError error={failed.error} retry={failed.retry} />}
      {!failed && (event.status === 'loading' || seats.status === 'loading') && <NeoLoading lines={6} />}
      {event.status === 'success' && seats.status === 'success' && <NeoSeatPicker event={event.data} seats={seats.data} />}
    </div>
  );
}

function NeoSeatPicker({ event, seats }: { event: DemoEvent; seats: Seat[] }) {
  const i18n = useI18n();
  const { t, locale } = i18n;
  const selection = useSeatSelection(event.id, seats);
  const rows = [...groupByRow(seats)];

  return (
    <div className={styles.seatsLayout}>
      <div className={styles.seatsMain}>
        <Link to={neoPaths.event(event.id)} className={styles.backLink}>
          ← {t('seats.back')}
        </Link>
        <h1 className={styles.eventTitle}>{t('seats.title')}</h1>
        <p className={styles.muted}>
          {event.title} · {t('seats.hint', { max: MAX_SEATS_PER_ORDER })}
        </p>
        <Legend />
        <div className={styles.hallScroll}>
          <div className={styles.hall} style={{ ['--seats' as string]: event.hall.seatsPerRow }}>
            <div className={styles.stage}>{t('seats.stage')}</div>
            {rows.map(([row, rowSeats]) => (
              <div key={row} className={styles.seatRow} role="group" aria-label={t('seats.row', { row })}>
                <span className={styles.rowLabel} aria-hidden="true">
                  {row}
                </span>
                {rowSeats.map((seat) => {
                  const selected = selection.isSelected(seat);
                  return (
                    <button
                      key={seat.id}
                      type="button"
                      className={styles.seat}
                      data-zone={seat.zone}
                      data-state={selected ? 'selected' : seat.status === 'AVAILABLE' ? 'free' : 'taken'}
                      aria-pressed={selected}
                      aria-disabled={seat.status !== 'AVAILABLE' && !selected}
                      aria-label={seatAriaLabel(seat, selected, i18n)}
                      onClick={() => selection.toggle(seat)}
                    />
                  );
                })}
              </div>
            ))}
          </div>
        </div>
        <p className={styles.seatMessage} role="status" aria-live="polite">
          {selection.message}
        </p>
      </div>

      <aside className={styles.summary} aria-label={t('checkout.summary')}>
        <h2 className={styles.subTitle}>{t('checkout.summary')}</h2>
        {selection.selectedSeats.length === 0 ? (
          <p className={styles.muted}>{t('seats.none')}</p>
        ) : (
          <ul className={styles.selectedList}>
            {selection.selectedSeats.map((seat) => (
              <li key={seat.id}>
                <span>
                  {t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber })}
                  <small>{t(`zone.${seat.zone}`)}</small>
                </span>
                <span>{formatMoney(seat.priceMinor, locale)}</span>
                <button
                  type="button"
                  className={styles.removeSeat}
                  aria-label={t('seats.remove', { seat: seatLabel(seat) })}
                  onClick={() => selection.toggle(seat)}
                >
                  ×
                </button>
              </li>
            ))}
          </ul>
        )}
        <div className={styles.totalRow}>
          <span>{t('seats.total')}</span>
          <strong>{formatMoney(selection.total, locale)}</strong>
        </div>
        {selection.selectedSeats.length > 0 ? (
          <Link to={neoPaths.checkout(event.id)} className={styles.buttonPrimary}>
            {t('seats.continue')} · {t('seats.count', { count: selection.selectedSeats.length })}
          </Link>
        ) : (
          <button type="button" className={styles.buttonPrimary} disabled>
            {t('seats.continue')}
          </button>
        )}
      </aside>
    </div>
  );
}

function Legend() {
  const { t } = useI18n();
  return (
    <ul className={styles.legend}>
      <li>
        <span className={styles.seat} data-state="free" data-zone="parterre" aria-hidden="true" />
        {t('seats.available')}
      </li>
      <li>
        <span className={styles.seat} data-state="taken" aria-hidden="true" />
        {t('seats.taken')}
      </li>
      <li>
        <span className={styles.seat} data-state="selected" aria-hidden="true" />
        {t('seats.selected')}
      </li>
    </ul>
  );
}
