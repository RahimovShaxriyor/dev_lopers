import { Link } from 'react-router';
import { useSeatSelection } from '../../shared/booking/useSeatSelection';
import { formatMoney } from '../../shared/domain/format';
import { groupByRow, MAX_SEATS_PER_ORDER, seatLabel } from '../../shared/domain/seating';
import { useEvent, useEventId, useSeats } from '../../shared/hooks/useEventData';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent, Seat } from '../../shared/types';
import { seatAriaLabel } from '../../shared/ui/seatLabel';
import styles from './Immersive.module.css';
import { ImmersiveError, ImmersiveLoading } from './ImmersiveStates';
import { immersivePaths } from './paths';

export function ImmersiveSeatsPage() {
  const eventId = useEventId();
  const event = useEvent(eventId);
  const seats = useSeats(eventId);
  const failed = event.status === 'error' ? event : seats.status === 'error' ? seats : null;
  if (failed && failed.status === 'error') {
    return (
      <div className={styles.page}>
        <ImmersiveError error={failed.error} retry={failed.retry} />
      </div>
    );
  }
  if (event.status !== 'success' || seats.status !== 'success') {
    return <ImmersiveLoading tall />;
  }
  return <Picker event={event.data} seats={seats.data} />;
}

function Picker({ event, seats }: { event: DemoEvent; seats: Seat[] }) {
  const i18n = useI18n();
  const { t, locale } = i18n;
  const selection = useSeatSelection(event.id, seats);
  const rows = [...groupByRow(seats)];

  return (
    <div
      className={styles.seatsPage}
      style={{ ['--accent' as string]: event.palette[0], ['--accent-2' as string]: event.palette[1] }}
    >
      <div className={styles.seatsHead}>
        <Link to={immersivePaths.event(event.id)} className={styles.back}>
          ← {t('seats.back')}
        </Link>
        <h1 className={styles.pageTitle}>{event.title}</h1>
        <p className={styles.muted}>{t('seats.hint', { max: MAX_SEATS_PER_ORDER })}</p>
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
        </ul>
      </div>

      {/* the hall is tilted in 3D, as if you look at it from the back of the room */}
      <div className={styles.hallViewport}>
        <div className={styles.hall}>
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
      <p className={styles.notice} role="status" aria-live="polite">
        {selection.message}
      </p>

      <aside className={styles.orderPanel} aria-label={t('checkout.summary')}>
        <div className={styles.orderSeats}>
          <span className={styles.muted}>{t('seats.count', { count: selection.selectedSeats.length })}</span>
          <div className={styles.chips}>
            {selection.selectedSeats.length === 0 && <span className={styles.muted}>{t('seats.none')}</span>}
            {selection.selectedSeats.map((seat) => (
              <button
                key={seat.id}
                type="button"
                className={styles.chip}
                aria-label={t('seats.remove', { seat: seatLabel(seat) })}
                onClick={() => selection.toggle(seat)}
              >
                {seatLabel(seat)} ×
              </button>
            ))}
          </div>
        </div>
        <div className={styles.orderTotal}>
          <span className={styles.muted}>{t('seats.total')}</span>
          <strong>{formatMoney(selection.total, locale)}</strong>
        </div>
        {selection.selectedSeats.length > 0 ? (
          <Link to={immersivePaths.checkout(event.id)} className={styles.button}>
            {t('seats.continue')}
          </Link>
        ) : (
          <button type="button" className={styles.button} disabled>
            {t('seats.continue')}
          </button>
        )}
      </aside>
    </div>
  );
}
