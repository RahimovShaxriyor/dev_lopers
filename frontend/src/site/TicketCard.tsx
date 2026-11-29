import { Link } from 'react-router';
import type { EventDto, SeatDto, TicketDto } from '../api/types';
import { formatMoney } from '../shared/domain/format';
import { useEventFacts } from '../shared/hooks/useEventFacts';
import { useI18n } from '../shared/i18n/context';
import { Poster } from '../shared/ui/Poster';
import { QrCode } from '../shared/ui/QrCode';
import { paths } from './paths';
import styles from './Site.module.css';

/** Ticket with QR code; used on the success screen and on the ticket page. */
export function TicketCard({ event, ticket, seat }: { event: EventDto; ticket: TicketDto; seat: SeatDto | undefined }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  return (
    <>
      <Poster seed={event.id} palette={facts.palette} className={styles.ticketPoster} />
      <div className={styles.ticketBody}>
        <span className={styles.kicker}>{t(`ticket.status.${ticket.status}`)}</span>
        <h2>{event.title}</h2>
        <p>
          {facts.date} · {facts.time}
        </p>
        <p>{facts.venue}</p>
        {seat && (
          <p>
            {t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber })} · {formatMoney(seat.priceMinor, locale, seat.currency)}
          </p>
        )}
        <Link to={paths.ticket(ticket.id)} className={styles.ticketLink}>
          {t('ticket.open')}
        </Link>
      </div>
      <div className={styles.ticketStub}>
        <QrCode value={ticket.qrToken} label={t('ticket.qr')} className={styles.qr} />
      </div>
    </>
  );
}
