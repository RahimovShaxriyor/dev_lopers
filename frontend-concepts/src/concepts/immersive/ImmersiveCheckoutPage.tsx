import { motion } from 'motion/react';
import { Link } from 'react-router';
import { useCheckout } from '../../shared/booking/useCheckout';
import { useOrder } from '../../shared/booking/useOrder';
import { formatMoney } from '../../shared/domain/format';
import { seatLabel } from '../../shared/domain/seating';
import { useEvent, useEventId, useSeats } from '../../shared/hooks/useEventData';
import { useEventFacts } from '../../shared/hooks/useEventFacts';
import { useFocusOnMount } from '../../shared/hooks/usePageChrome';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent, Seat } from '../../shared/types';
import { CheckoutFields } from '../../shared/ui/CheckoutFields';
import { DemoQr } from '../../shared/ui/DemoQr';
import { Poster } from '../../shared/ui/Poster';
import styles from './Immersive.module.css';
import { ImmersiveError, ImmersiveLoading } from './ImmersiveStates';
import { immersivePaths } from './paths';

export function ImmersiveCheckoutPage() {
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
  return <Checkout event={event.data} seats={seats.data} />;
}

function Checkout({ event, seats }: { event: DemoEvent; seats: Seat[] }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  const order = useOrder(event.id, seats);
  const checkout = useCheckout(event.id, order.seats, 'imm');
  const accent = { ['--accent' as string]: event.palette[0], ['--accent-2' as string]: event.palette[1] };

  if (checkout.status.step === 'done') {
    const { code, seats: bookedSeats, total } = checkout.status;
    return (
      <section className={styles.page} style={accent} aria-labelledby="imm-success-title">
        <div className={styles.success}>
          <SuccessHeading text={t('success.title')} />
          <p className={styles.muted}>{t('success.text')}</p>
          <motion.div
            className={styles.ticket}
            initial={{ rotateY: 90, opacity: 0 }}
            animate={{ rotateY: 0, opacity: 1 }}
            transition={{ duration: 0.9, ease: [0.22, 1, 0.36, 1] }}
          >
            <Poster event={event} variant="cinema" className={styles.ticketPoster} />
            <div className={styles.ticketBody}>
              <span className={styles.kicker}>{t('demo.badge')}</span>
              <h2>{event.title}</h2>
              <p>
                {facts.date} · {facts.time}
              </p>
              <p>{facts.place}</p>
              <p>{bookedSeats.map(seatLabel).join(', ')}</p>
              <strong>{formatMoney(total, locale)}</strong>
            </div>
            <div className={styles.ticketStub}>
              <DemoQr seed={event.id * 41 + total} label={t('success.qr')} className={styles.qr} />
              <span className={styles.muted}>{t('success.code')}</span>
              <strong>{code}</strong>
            </div>
          </motion.div>
          <Link to={immersivePaths.home} className={styles.buttonGhost}>
            {t('success.again')}
          </Link>
        </div>
      </section>
    );
  }

  if (order.seats.length === 0) {
    return (
      <div className={styles.page}>
        <div className={styles.statePanel}>
          <h1>{t('checkout.noSeats')}</h1>
          <Link to={immersivePaths.seats(event.id)} className={styles.button}>
            {t('checkout.toSeats')}
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className={`${styles.page} ${styles.checkout}`} style={accent}>
      <div className={styles.checkoutVisual} aria-hidden="true">
        <Poster event={event} variant="cinema" className={styles.heroPoster} />
        <div className={styles.heroShade} />
      </div>
      <form className={styles.checkoutForm} onSubmit={checkout.submit} noValidate>
        <Link to={immersivePaths.seats(event.id)} className={styles.back}>
          ← {t('checkout.back')}
        </Link>
        <h1 className={styles.pageTitle}>{t('checkout.title')}</h1>
        <section className={styles.summaryCard} aria-label={t('checkout.summary')}>
          <p className={styles.summaryTitle}>{event.title}</p>
          <p className={styles.muted}>
            {facts.date} · {facts.time} · {facts.place}
          </p>
          <ul className={styles.summaryList}>
            {order.seats.map((seat) => (
              <li key={seat.id}>
                <span>{t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber })}</span>
                <span>{formatMoney(seat.priceMinor, locale)}</span>
              </li>
            ))}
          </ul>
          <div className={styles.summaryTotal}>
            <span>{t('seats.total')}</span>
            <strong>{formatMoney(order.total, locale)}</strong>
          </div>
        </section>
        <h2 className={styles.blockTitle}>{t('checkout.contacts')}</h2>
        <CheckoutFields
          idPrefix="imm"
          form={checkout.form}
          errors={checkout.errors}
          update={checkout.update}
          classes={{
            field: styles.field,
            label: styles.fieldLabel,
            input: styles.input,
            hint: styles.fieldHint,
            error: styles.fieldError,
            checkbox: styles.checkbox,
          }}
        />
        {checkout.hasErrors && (
          <p className={styles.fieldError} role="alert">
            {t('checkout.fixErrors')}
          </p>
        )}
        <button type="submit" className={styles.button} disabled={checkout.status.step === 'submitting'}>
          {checkout.status.step === 'submitting' ? t('checkout.submitting') : t('checkout.submit')}
        </button>
        <p className={styles.muted}>{t('checkout.demoNote')}</p>
      </form>
    </div>
  );
}

/** Gets the focus when the success screen replaces the form. */
function SuccessHeading({ text }: { text: string }) {
  const heading = useFocusOnMount<HTMLHeadingElement>();
  return (
    <h1 id="imm-success-title" ref={heading} tabIndex={-1} className={styles.pageTitle}>
      {text}
    </h1>
  );
}
