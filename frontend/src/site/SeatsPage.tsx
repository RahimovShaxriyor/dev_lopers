import { Link, useNavigate } from 'react-router';
import type { EventDto, SeatDto } from '../api/types';
import { useAuth } from '../auth/context';
import { useSeatSelection } from '../shared/booking/useSeatSelection';
import { formatMoney } from '../shared/domain/format';
import { groupByRow, MAX_SEATS_PER_ORDER, priceTiers, seatLabel, tierRank } from '../shared/domain/seating';
import { useEvent, useEventId, useSeats } from '../shared/hooks/useApiData';
import { useEventFacts } from '../shared/hooks/useEventFacts';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { seatAriaLabel } from '../shared/ui/seatLabel';
import { paths } from './paths';
import styles from './Site.module.css';
import { ErrorPanel, Loading, PageShell } from './States';

export function SeatsPage() {
  const eventId = useEventId();
  const event = useEvent(eventId);
  const seats = useSeats(eventId);
  const failed = event.status === 'error' ? event : seats.status === 'error' ? seats : null;
  if (failed && failed.status === 'error') {
    return (
      <PageShell>
        <ErrorPanel error={failed.error} retry={failed.retry} />
      </PageShell>
    );
  }
  if (event.status !== 'success' || seats.status !== 'success') {
    return <Loading tall />;
  }
  return <Picker event={event.data} seats={seats.data} reload={seats.retry} />;
}

function Picker({ event, seats, reload }: { event: EventDto; seats: SeatDto[]; reload: () => void }) {
  const i18n = useI18n();
  const { t, locale } = i18n;
  const { session } = useAuth();
  const navigate = useNavigate();
  const facts = useEventFacts(event);
  const selection = useSeatSelection(event.id, seats);
  const rows = groupByRow(seats);
  const tiers = priceTiers(seats);
  useDocumentTitle(`${t('seats.title')} — ${event.title}`);

  const continueTo = paths.checkout(event.id);
  const goOn = () =>
    navigate(session.status === 'signedIn' ? continueTo : `${paths.login}?next=${encodeURIComponent(continueTo)}`);

  return (
    <div
      className={styles.seatsPage}
      style={{ ['--accent' as string]: facts.palette[0], ['--accent-2' as string]: facts.palette[1] }}
    >
      <div className={styles.seatsHead}>
        <Link to={paths.event(event.id)} className={styles.back}>
          ← {t('seats.back')}
        </Link>
        <h1 className={styles.pageTitle}>{event.title}</h1>
        <p className={styles.muted}>
          {facts.date} · {facts.time} · {t('seats.hint', { max: MAX_SEATS_PER_ORDER })}
        </p>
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
          {tiers.map((tier) => (
            <li key={tier.priceMinor}>
              <span className={styles.seat} data-state="free" data-rank={tier.rank} aria-hidden="true" />
              {formatMoney(tier.priceMinor, locale, seats[0]?.currency)}
            </li>
          ))}
          <li>
            <button type="button" className={styles.linkButton} onClick={reload}>
              {t('seats.refresh')}
            </button>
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
                    data-rank={tierRank(tiers, seat)}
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
          <strong>{formatMoney(selection.total, locale, seats[0]?.currency)}</strong>
        </div>
        <button type="button" className={styles.button} disabled={selection.selectedSeats.length === 0} onClick={goOn}>
          {session.status === 'signedOut' ? t('seats.loginToContinue') : t('seats.continue')}
        </button>
      </aside>
    </div>
  );
}
