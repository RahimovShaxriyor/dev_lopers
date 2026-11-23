import { motion } from 'motion/react';
import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { serverNow } from '../api/http';
import type { EventDto, SeatDto, TicketDto } from '../api/types';
import { useCheckoutFlow, type CheckoutProblem } from '../shared/booking/useCheckoutFlow';
import { useSeatSelection } from '../shared/booking/useSeatSelection';
import { formatMoney } from '../shared/domain/format';
import { seatLabel, totalPrice } from '../shared/domain/seating';
import { useEvent, useEventId, useSeats } from '../shared/hooks/useApiData';
import { useEventFacts } from '../shared/hooks/useEventFacts';
import { useDocumentTitle, useFocusOnMount } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { errorMessage } from '../shared/i18n/errorMessage';
import { Poster } from '../shared/ui/Poster';
import { QrCode } from '../shared/ui/QrCode';
import { paths } from './paths';
import styles from './Site.module.css';
import { ErrorPanel, Loading, PageShell } from './States';

/** Test cards of the mock payment provider (payment-service). Real providers come with stage 4. */
const TEST_CARDS = [
  { token: 'tok_success', label: 'checkout.cardSuccess' },
  { token: 'tok_fail', label: 'checkout.cardDecline' },
] as const;

export function CheckoutPage() {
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
  return <Checkout event={event.data} seats={seats.data} />;
}

function Checkout({ event, seats }: { event: EventDto; seats: SeatDto[] }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  const selection = useSeatSelection(event.id, seats);
  const flow = useCheckoutFlow(event.id);
  const [card, setCard] = useState<string>(TEST_CARDS[0].token);
  useDocumentTitle(`${t('checkout.title')} — ${event.title}`);
  const accent = { ['--accent' as string]: facts.palette[0], ['--accent-2' as string]: facts.palette[1] };
  const { state } = flow;

  if (state.step === 'restoring') {
    return <Loading tall />;
  }
  if (state.step === 'done') {
    return <Success event={event} tickets={state.tickets} seats={seats} partial={state.partial} />;
  }
  if (state.step === 'ticketsError') {
    return (
      <PageShell>
        <div className={styles.statePanel} role="alert">
          <h1>{t('checkout.ticketsError')}</h1>
          <button type="button" className={styles.button} onClick={flow.retryTickets}>
            {t('checkout.retryTickets')}
          </button>
        </div>
      </PageShell>
    );
  }

  // seats of the order: the selection before reserving, the bookings after
  const orderSeats =
    state.step === 'payment' || state.step === 'paying' || state.step === 'confirming'
      ? seats.filter((seat) => state.bookings.some((booking) => booking.seatId === seat.id))
      : selection.selectedSeats;
  const total =
    state.step === 'payment' || state.step === 'paying' || state.step === 'confirming'
      ? state.bookings.reduce((sum, booking) => sum + booking.amountMinor, 0)
      : totalPrice(orderSeats);

  if (state.step === 'review' && orderSeats.length === 0) {
    return (
      <PageShell>
        <div className={styles.statePanel}>
          <h1>{t('checkout.noSeats')}</h1>
          {flow.problem && <ProblemText problem={flow.problem} />}
          <Link to={paths.seats(event.id)} className={styles.button}>
            {t('checkout.toSeats')}
          </Link>
        </div>
      </PageShell>
    );
  }

  return (
    <div className={`${styles.page} ${styles.checkout}`} style={accent}>
      <div className={styles.checkoutVisual} aria-hidden="true">
        <Poster seed={event.id} palette={facts.palette} className={styles.heroPoster} />
        <div className={styles.heroShade} />
      </div>
      <div className={styles.checkoutForm}>
        {(state.step === 'review' || state.step === 'expired') && (
          <Link to={paths.seats(event.id)} className={styles.back}>
            ← {t('checkout.back')}
          </Link>
        )}
        <h1 className={styles.pageTitle}>{t('checkout.title')}</h1>

        <section className={styles.summaryCard} aria-label={t('checkout.summary')}>
          <p className={styles.summaryTitle}>{event.title}</p>
          <p className={styles.muted}>
            {facts.date} · {facts.time} · {facts.venue}
          </p>
          <ul className={styles.summaryList}>
            {orderSeats.map((seat) => (
              <li key={seat.id}>
                <span>{t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber })}</span>
                <span>{formatMoney(seat.priceMinor, locale)}</span>
              </li>
            ))}
          </ul>
          <div className={styles.summaryTotal}>
            <span>{t('seats.total')}</span>
            <strong>{formatMoney(total, locale)}</strong>
          </div>
        </section>

        {flow.problem && <ProblemText problem={flow.problem} />}

        {state.step === 'expired' && <FocusedAlert text={t('checkout.expired')} />}

        {(state.step === 'review' || state.step === 'reserving') && (
          <>
            <p className={styles.muted}>{t('checkout.reserveHint')}</p>
            <button
              type="button"
              className={styles.button}
              disabled={state.step === 'reserving'}
              onClick={() => void flow.reserve(orderSeats)}
            >
              {state.step === 'reserving' ? t('checkout.reserving') : t('checkout.reserve')}
            </button>
          </>
        )}

        {(state.step === 'payment' || state.step === 'paying') && (
          <>
            <StepHeading text={t('checkout.payment')} />
            {/* the hold timer runs only while waiting for the visitor; during a payment the server decides */}
            {state.step === 'payment' && <Countdown until={state.expiresAt} onExpire={() => void flow.expire()} />}
            <fieldset className={styles.cards} disabled={state.step === 'paying'}>
              <legend className="visually-hidden">{t('checkout.payment')}</legend>
              <p className={styles.testNote}>{t('checkout.testMode')}</p>
              {TEST_CARDS.map((option) => (
                <label key={option.token} className={styles.cardOption}>
                  <input
                    type="radio"
                    name="card"
                    value={option.token}
                    checked={card === option.token}
                    onChange={() => setCard(option.token)}
                  />
                  <span>
                    {t('checkout.testCard')}: {t(option.label)}
                  </span>
                </label>
              ))}
            </fieldset>
            <button
              type="button"
              className={styles.button}
              disabled={state.step === 'paying'}
              onClick={() => void flow.pay(card)}
            >
              {state.step === 'paying' ? t('checkout.paying') : t('checkout.pay', { amount: formatMoney(total, locale) })}
            </button>
            {state.step === 'payment' && (
              <button type="button" className={styles.buttonGhost} onClick={() => void flow.cancel()}>
                {t('checkout.cancel')}
              </button>
            )}
          </>
        )}

        {state.step === 'confirming' && <Confirming text={t('checkout.confirming')} />}
      </div>
    </div>
  );
}

function ProblemText({ problem }: { problem: NonNullable<CheckoutProblem> }) {
  const { t } = useI18n();
  const seat = problem.seat ? seatLabel(problem.seat) : '';
  return (
    <p className={styles.fieldError} role="alert">
      {errorMessage(problem.error, t, { seat })}
    </p>
  );
}

/** Heading of a new checkout step: gets the focus, so keyboard and screen reader users land on it. */
function StepHeading({ text }: { text: string }) {
  const heading = useFocusOnMount<HTMLHeadingElement>();
  return (
    <h2 ref={heading} tabIndex={-1} className={styles.blockTitle}>
      {text}
    </h2>
  );
}

function FocusedAlert({ text }: { text: string }) {
  const alert = useFocusOnMount<HTMLParagraphElement>();
  return (
    <p ref={alert} tabIndex={-1} className={styles.fieldError} role="alert">
      {text}
    </p>
  );
}

function Confirming({ text }: { text: string }) {
  const status = useFocusOnMount<HTMLParagraphElement>();
  return (
    <p ref={status} tabIndex={-1} className={styles.muted} role="status">
      <span className={styles.spinner} aria-hidden="true" /> {text}
    </p>
  );
}

/**
 * "Seats are held for 9:41". Counted by the server clock (the device clock may be wrong);
 * onExpire is called once when it reaches zero.
 */
function Countdown({ until, onExpire }: { until: string; onExpire: () => void }) {
  const { t } = useI18n();
  const [now, setNow] = useState(() => serverNow());
  const left = Math.max(0, Date.parse(until) - now);
  const expired = useRef(false);
  useEffect(() => {
    const timer = setInterval(() => setNow(serverNow()), 1000);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => {
    if (left === 0 && !expired.current) {
      expired.current = true;
      onExpire();
    }
  }, [left, onExpire]);
  const minutes = Math.floor(left / 60_000);
  const seconds = Math.floor((left % 60_000) / 1000);
  return (
    <p className={styles.holdTimer} role="timer" aria-live="off">
      {t('checkout.holdUntil', { time: `${minutes}:${String(seconds).padStart(2, '0')}` })}
    </p>
  );
}

function Success({
  event,
  tickets,
  seats,
  partial,
}: {
  event: EventDto;
  tickets: TicketDto[];
  seats: SeatDto[];
  partial: boolean;
}) {
  const { t } = useI18n();
  const heading = useFocusOnMount<HTMLHeadingElement>();
  const facts = useEventFacts(event);
  return (
    <section
      className={styles.page}
      style={{ ['--accent' as string]: facts.palette[0], ['--accent-2' as string]: facts.palette[1] }}
      aria-labelledby="success-title"
    >
      <div className={styles.success}>
        <h1 id="success-title" ref={heading} tabIndex={-1} className={styles.pageTitle}>
          {t('success.title')}
        </h1>
        {partial && (
          <p className={styles.testNote} role="status">
            {t('checkout.partial')}
          </p>
        )}
        <p className={styles.muted}>{t('success.text')}</p>
        {tickets.map((ticket, index) => (
          <motion.div
            key={ticket.id}
            className={styles.ticket}
            initial={{ rotateY: 90, opacity: 0 }}
            animate={{ rotateY: 0, opacity: 1 }}
            transition={{ duration: 0.9, delay: index * 0.15, ease: [0.22, 1, 0.36, 1] }}
          >
            <TicketCard event={event} ticket={ticket} seat={seats.find((seat) => seat.id === ticket.seatId)} />
          </motion.div>
        ))}
        <Link to={paths.home} className={styles.buttonGhost}>
          {t('success.again')}
        </Link>
      </div>
    </section>
  );
}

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
            {t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber })} · {formatMoney(seat.priceMinor, locale)}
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
