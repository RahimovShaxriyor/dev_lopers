import { useRef, useState, type KeyboardEvent } from 'react';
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
  const [focusedId, setFocusedId] = useState<number | null>(null);
  const seatButtons = useRef(new Map<number, HTMLButtonElement>());
  const selectable = (seat: SeatDto) => seat.status === 'AVAILABLE' || selection.isSelected(seat);
  const activeId = seats.find((seat) => seat.id === focusedId && selectable(seat))?.id
    ?? rows.flatMap(([, row]) => row).find(selectable)?.id;
  const moveFocus = (keyEvent: KeyboardEvent<HTMLButtonElement>, seat: SeatDto) => {
    const rowIndex = rows.findIndex(([label]) => label === seat.rowLabel);
    let target: SeatDto | undefined;
    const row = rows[rowIndex]?.[1].filter(selectable) ?? [];
    const index = row.findIndex((item) => item.id === seat.id);
    switch (keyEvent.key) {
      case 'ArrowLeft': target = row[index - 1]; break;
      case 'ArrowRight': target = row[index + 1]; break;
      case 'Home': target = row[0]; break;
      case 'End': target = row[row.length - 1]; break;
      case 'ArrowUp':
      case 'ArrowDown': {
        const step = keyEvent.key === 'ArrowUp' ? -1 : 1;
        for (let next = rowIndex + step; next >= 0 && next < rows.length; next += step) {
          target = rows[next]?.[1].filter(selectable).sort((a, b) =>
            Math.abs(a.seatNumber - seat.seatNumber) - Math.abs(b.seatNumber - seat.seatNumber))[0];
          if (target) break;
        }
        break;
      }
      default: return;
    }
    keyEvent.preventDefault();
    if (target) seatButtons.current.get(target.id)?.focus();
  };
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
        <h1 className={`${styles.pageTitle} ${event.title.length > 40 ? styles.pageTitleLong : ''}`}>{event.title}</h1>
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
              {formatMoney(tier.priceMinor, locale)}
            </li>
          ))}
          <li>
            <button type="button" className={styles.linkButton} onClick={reload}>
              {t('seats.refresh')}
            </button>
          </li>
        </ul>
      </div>

      <p id="seat-navigation" className={styles.muted}>{t('seats.navigation')}</p>
      <div className={styles.hallViewport} role="group" aria-label={t('seats.title')} aria-describedby="seat-navigation">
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
                    disabled={seat.status !== 'AVAILABLE' && !selected}
                    tabIndex={seat.id === activeId ? 0 : -1}
                    ref={(button) => {
                      if (button) seatButtons.current.set(seat.id, button);
                      else seatButtons.current.delete(seat.id);
                    }}
                    onFocus={() => setFocusedId(seat.id)}
                    onKeyDown={(keyEvent) => moveFocus(keyEvent, seat)}
                    onClick={() => selection.toggle(seat)}
                  >
                    {selected ? '✓' : seat.seatNumber}
                  </button>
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
        <button type="button" className={styles.button} disabled={selection.selectedSeats.length === 0} onClick={goOn}>
          {session.status === 'signedOut' ? t('seats.loginToContinue') : t('seats.continue')}
        </button>
      </aside>
    </div>
  );
}
