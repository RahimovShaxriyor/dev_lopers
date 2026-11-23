import { useCallback } from 'react';
import { useParams } from 'react-router';
import { api } from '../api/endpoints';
import { useAsync } from '../shared/hooks/useAsync';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { TicketCard } from './CheckoutPage';
import styles from './Site.module.css';
import { ErrorPanel, Loading, PageShell } from './States';

/** One ticket with its QR code. Only the owner (or an admin) gets it from the API; others get 404. */
export function TicketPage() {
  const { ticketId = '' } = useParams();
  const { t } = useI18n();
  useDocumentTitle(`${t('ticket.title')} — Chipta`);
  const loader = useCallback(async () => {
    const ticket = await api.ticket(ticketId);
    const [event, seats] = await Promise.all([api.event(ticket.eventId), api.seats(ticket.eventId)]);
    return { ticket, event, seat: seats.find((seat) => seat.id === ticket.seatId) };
  }, [ticketId]);
  const data = useAsync(loader);

  return (
    <PageShell>
      {data.status === 'loading' && <Loading />}
      {data.status === 'error' && <ErrorPanel error={data.error} retry={data.retry} />}
      {data.status === 'success' && (
        <div className={styles.success}>
          <h1 className={styles.pageTitle}>{t('ticket.title')}</h1>
          <div className={styles.ticket}>
            <TicketCard event={data.data.event} ticket={data.data.ticket} seat={data.data.seat} />
          </div>
        </div>
      )}
    </PageShell>
  );
}
