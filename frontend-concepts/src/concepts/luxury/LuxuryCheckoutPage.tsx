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
import styles from './Luxury.module.css';
import { LuxuryError, LuxuryLoading } from './LuxuryStates';
import { luxuryPaths } from './paths';

export function LuxuryCheckoutPage() {
  const eventId = useEventId();
  const event = useEvent(eventId);
  const seats = useSeats(eventId);
  const failed = event.status === 'error' ? event : seats.status === 'error' ? seats : null;
  return (
    <div className={styles.page}>
      {failed && failed.status === 'error' && <LuxuryError error={failed.error} retry={failed.retry} />}
      {!failed && (event.status === 'loading' || seats.status === 'loading') && <LuxuryLoading lines={4} />}
      {event.status === 'success' && seats.status === 'success' && <Checkout event={event.data} seats={seats.data} />}
    </div>
  );
}

function Checkout({ event, seats }: { event: DemoEvent; seats: Seat[] }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  const order = useOrder(event.id, seats);
  const checkout = useCheckout(event.id, order.seats, 'lux');

  if (checkout.status.step === 'done') {
    return <Success event={event} code={checkout.status.code} seats={checkout.status.seats} total={checkout.status.total} />;
  }
  if (order.seats.length === 0) {
    return (
      <div className={styles.statePanel}>
        <h1>{t('checkout.noSeats')}</h1>
        <Link to={luxuryPaths.seats(event.id)} className={styles.button}>
          {t('checkout.toSeats')}
        </Link>
      </div>
    );
  }

  return (
    <div className={styles.checkout}>
      <Link to={luxuryPaths.seats(event.id)} className={styles.back}>
        ← {t('checkout.back')}
      </Link>
      <h1 className={styles.pageTitle}>{t('checkout.title')}</h1>
      <section className={styles.orderCard} aria-label={t('checkout.summary')}>
        <div>
          <p className={styles.orderEvent}>{event.title}</p>
          <p className={styles.meta}>
            {facts.date} · {facts.time} · {facts.place}
          </p>
          <p className={styles.meta}>
            {order.seats.map(seatLabel).join(', ')} · {t('seats.count', { count: order.seats.length })}
          </p>
        </div>
        <strong className={styles.orderSum}>{formatMoney(order.total, locale)}</strong>
      </section>

      <form className={styles.form} onSubmit={checkout.submit} noValidate>
        <h2 className={styles.smallTitle}>{t('checkout.contacts')}</h2>
        <CheckoutFields
          idPrefix="lux"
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
        <p className={styles.meta}>{t('checkout.demoNote')}</p>
      </form>
    </div>
  );
}

function Success({ event, code, seats, total }: { event: DemoEvent; code: string; seats: readonly Seat[]; total: number }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  const heading = useFocusOnMount<HTMLHeadingElement>();
  return (
    <section className={styles.success} aria-labelledby="lux-success-title">
      <h1 id="lux-success-title" ref={heading} tabIndex={-1} className={styles.pageTitle}>
        {t('success.title')}
      </h1>
      <p className={styles.lead}>{t('success.text')}</p>
      <motion.div
        className={styles.paperTicket}
        initial={{ opacity: 0, y: 60, rotate: -4 }}
        animate={{ opacity: 1, y: 0, rotate: 0 }}
        transition={{ type: 'spring', stiffness: 90, damping: 14 }}
      >
        <div className={styles.paperBand}>
          Chipta <span>{t('demo.badge')}</span>
        </div>
        <div className={styles.paperBody}>
          <h2>{event.title}</h2>
          <p>
            {facts.date} · {facts.time}
          </p>
          <p>{facts.place}</p>
          <p>{seats.map(seatLabel).join(', ')}</p>
          <p className={styles.orderSum}>{formatMoney(total, locale)}</p>
        </div>
        <div className={styles.paperStub}>
          <DemoQr seed={event.id * 37 + total} label={t('success.qr')} className={styles.qr} />
          <div>
            <span className={styles.meta}>{t('success.code')}</span>
            <strong>{code}</strong>
          </div>
        </div>
      </motion.div>
      <Link to={luxuryPaths.home} className={styles.buttonOutline}>
        {t('success.again')}
      </Link>
    </section>
  );
}
