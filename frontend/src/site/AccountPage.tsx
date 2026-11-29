import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { Link } from 'react-router';
import { api } from '../api/endpoints';
import { serverNow } from '../api/http';
import type { BookingDto, EventDto, TicketDto } from '../api/types';
import { useAuth } from '../auth/context';
import { formatDate, formatMoney, formatTime } from '../shared/domain/format';
import { useEventsById } from '../shared/hooks/useEventsById';
import { usePagedList, type PagedList } from '../shared/hooks/usePagedList';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { errorMessage } from '../shared/i18n/errorMessage';
import type { MessageKey } from '../shared/i18n/messages.ru';
import { ChangePasswordForm } from './ChangePasswordForm';
import { paths } from './paths';
import styles from './Site.module.css';
import { ErrorPanel, Loading } from './States';
import { useLogout } from './useLogout';

const PAGE_SIZE = 10;
const KNOWN_ROLES = ['USER', 'ORGANIZER', 'ADMIN'] as const;

export function AccountPage() {
  const { t } = useI18n();
  const { session } = useAuth();
  const logout = useLogout();
  /** A refund cancels the ticket: the tickets list is loaded again. */
  const [ticketsVersion, setTicketsVersion] = useState(0);
  useDocumentTitle(`${t('account.title')} — Chipta`);
  if (session.status !== 'signedIn') {
    return null; // RequireAuth shows this page only to a logged-in visitor
  }
  const roles = session.user.roles
    .map((role) => ((KNOWN_ROLES as readonly string[]).includes(role) ? t(`role.${role}` as MessageKey) : role))
    .join(', ');
  return (
    <div className={`${styles.page} ${styles.accountPage}`}>
      <h1 className={styles.pageTitle}>{t('account.title')}</h1>
      <dl className={styles.facts}>
        <div>
          <dt>{t('account.email')}</dt>
          <dd>{session.user.email}</dd>
        </div>
        <div>
          <dt>{t('account.roles')}</dt>
          <dd>{roles}</dd>
        </div>
      </dl>
      <MyTickets version={ticketsVersion} />
      <MyBookings onRefunded={() => setTicketsVersion((value) => value + 1)} />
      <section className={styles.accountSection} aria-labelledby="password-title">
        <h2 id="password-title" className={styles.blockTitle}>
          {t('password.title')}
        </h2>
        <ChangePasswordForm />
      </section>
      <button type="button" className={styles.buttonGhost} onClick={logout}>
        {t('account.logout')}
      </button>
    </div>
  );
}

function MyTickets({ version }: { version: number }) {
  const { t } = useI18n();
  // eslint-disable-next-line react-hooks/exhaustive-deps -- a new version means "load again"
  const load = useCallback((page: number) => api.myTickets(page, PAGE_SIZE), [version]);
  const paged = usePagedList<TicketDto>(load);
  const events = useEventsById(paged.list.status === 'ready' ? paged.list.items.map((ticket) => ticket.eventId) : []);
  return (
    <ListSection
      id="tickets"
      title={t('account.tickets')}
      empty={t('account.tickets.empty')}
      paged={paged}
      render={(ticket) => <TicketRow key={ticket.id} ticket={ticket} event={events.get(ticket.eventId)} />}
    />
  );
}

function MyBookings({ onRefunded }: { onRefunded: () => void }) {
  const { t } = useI18n();
  const load = useCallback((page: number) => api.myBookings(page, PAGE_SIZE), []);
  const paged = usePagedList<BookingDto>(load);
  const events = useEventsById(paged.list.status === 'ready' ? paged.list.items.map((item) => item.eventId) : []);
  return (
    <ListSection
      id="bookings"
      title={t('account.bookings')}
      empty={t('account.bookings.empty')}
      paged={paged}
      render={(item) => (
        <BookingRow
          key={item.id}
          booking={item}
          event={events.get(item.eventId)}
          onChange={(changed) => {
            paged.replace(changed);
            onRefunded();
          }}
        />
      )}
    />
  );
}

/** A list with its four states: loading, error (with retry; 401 says to log in again), empty, items + "load more". */
function ListSection<T extends { id: number | string }>({
  id,
  title,
  empty,
  paged,
  render,
}: {
  id: string;
  title: string;
  empty: string;
  paged: { list: PagedList<T>; retry: () => void; loadMore: () => void; hasMore: boolean };
  render: (item: T) => ReactNode;
}) {
  const { t } = useI18n();
  const { list } = paged;
  return (
    <section className={styles.accountSection} aria-labelledby={`${id}-title`} aria-busy={list.status === 'loading'}>
      <h2 id={`${id}-title`} className={styles.blockTitle}>
        {title}
      </h2>
      {list.status === 'loading' && <Loading />}
      {list.status === 'error' && <ErrorPanel error={list.error} retry={paged.retry} />}
      {list.status === 'ready' && list.items.length === 0 && <p className={styles.muted}>{empty}</p>}
      {list.status === 'ready' && list.items.length > 0 && (
        <>
          <ul className={styles.accountList}>{list.items.map(render)}</ul>
          {list.more.status === 'error' && (
            <p className={styles.fieldError} role="alert">
              {errorMessage(list.more.error, t)}
            </p>
          )}
          {paged.hasMore && (
            <button
              type="button"
              className={styles.buttonGhost}
              disabled={list.more.status === 'loading'}
              onClick={paged.loadMore}
            >
              {list.more.status === 'loading' ? t('state.loading') : t('account.loadMore')}
            </button>
          )}
        </>
      )}
    </section>
  );
}

function EventLine({ event, fallbackId }: { event: EventDto | undefined; fallbackId: number }) {
  const { t, locale } = useI18n();
  if (!event) {
    return <strong>{t('account.event', { id: fallbackId })}</strong>;
  }
  return (
    <>
      <strong>{event.title}</strong>
      <span className={styles.muted}>
        {formatDate(event.startsAt, locale)} · {formatTime(event.startsAt, locale)} · {event.venue}
      </span>
    </>
  );
}

function TicketRow({ ticket, event }: { ticket: TicketDto; event: EventDto | undefined }) {
  const { t } = useI18n();
  return (
    <li className={styles.accountItem}>
      <div className={styles.accountItemText}>
        <EventLine event={event} fallbackId={ticket.eventId} />
        <span className={styles.kicker}>{t(`ticket.status.${ticket.status}`)}</span>
      </div>
      <Link to={paths.ticket(ticket.id)} className={styles.ticketLink}>
        {t('account.ticket.open')}
      </Link>
    </li>
  );
}

/** A paid booking can be refunded in full until the event starts (the server checks it again). */
function refundable(booking: BookingDto, event: EventDto | undefined): boolean {
  return booking.status === 'CONFIRMED' && (!event || Date.parse(event.startsAt) > serverNow());
}

function BookingRow({
  booking,
  event,
  onChange,
}: {
  booking: BookingDto;
  event: EventDto | undefined;
  onChange: (booking: BookingDto) => void;
}) {
  const { t, locale } = useI18n();
  const [step, setStep] = useState<'idle' | 'confirm' | 'busy'>('idle');
  const [error, setError] = useState<unknown>(null);
  const confirmButton = useRef<HTMLButtonElement>(null);
  const refundButton = useRef<HTMLButtonElement>(null);
  const status = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    if (step === 'confirm') {
      confirmButton.current?.focus();
    }
  }, [step]);

  const refund = async () => {
    setStep('busy');
    setError(null);
    try {
      onChange(await api.refundBooking(booking.id));
      setStep('idle');
      status.current?.focus(); // the button is gone: the new status is announced instead
    } catch (caught) {
      setError(caught);
      setStep('idle');
    }
  };

  const statusKey = `booking.status.${booking.status}` as MessageKey;
  return (
    <li className={styles.accountItem}>
      <div className={styles.accountItemText}>
        <EventLine event={event} fallbackId={booking.eventId} />
        <span>
          {formatMoney(booking.amountMinor, locale, booking.currency)} ·{' '}
          <span ref={status} tabIndex={-1} className={styles.kicker} role="status">
            {t(statusKey)}
            {booking.refundReason ? ` (${t(`booking.refundReason.${booking.refundReason}`)})` : ''}
          </span>
        </span>
        {Boolean(error) && (
          <span className={styles.fieldError} role="alert">
            {errorMessage(error, t)}
          </span>
        )}
      </div>
      <div className={styles.accountActions}>
        {booking.ticketId && (
          <Link to={paths.ticket(booking.ticketId)} className={styles.ticketLink}>
            {t('account.ticket.open')}
          </Link>
        )}
        {refundable(booking, event) && step !== 'confirm' && (
          <button
            ref={refundButton}
            type="button"
            className={styles.linkButton}
            disabled={step === 'busy'}
            onClick={() => setStep('confirm')}
          >
            {step === 'busy' ? t('account.refund.busy') : t('account.refund')}
          </button>
        )}
        {step === 'confirm' && (
          <span className={styles.confirmBox} role="group" aria-label={t('account.refund.confirm')}>
            <span>{t('account.refund.confirm')}</span>
            <button ref={confirmButton} type="button" className={styles.linkButton} onClick={() => void refund()}>
              {t('account.refund.yes')}
            </button>
            <button
              type="button"
              className={styles.linkButton}
              onClick={() => {
                setStep('idle');
                requestAnimationFrame(() => refundButton.current?.focus());
              }}
            >
              {t('account.refund.no')}
            </button>
          </span>
        )}
      </div>
    </li>
  );
}
