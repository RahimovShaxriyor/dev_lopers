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
import styles from './Neo.module.css';
import { NeoError, NeoLoading } from './NeoStates';
import { neoPaths } from './paths';

export function NeoCheckoutPage() {
  const eventId = useEventId();
  const event = useEvent(eventId);
  const seats = useSeats(eventId);
  const failed = event.status === 'error' ? event : seats.status === 'error' ? seats : null;
  return (
    <div className={styles.page}>
      {failed && failed.status === 'error' && <NeoError error={failed.error} retry={failed.retry} />}
      {!failed && (event.status === 'loading' || seats.status === 'loading') && <NeoLoading lines={5} />}
      {event.status === 'success' && seats.status === 'success' && <NeoCheckout event={event.data} seats={seats.data} />}
    </div>
  );
}

function NeoCheckout({ event, seats }: { event: DemoEvent; seats: Seat[] }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  const order = useOrder(event.id, seats);
  const checkout = useCheckout(event.id, order.seats, 'neo');

  if (checkout.status.step === 'done') {
    return <NeoSuccess event={event} code={checkout.status.code} seats={checkout.status.seats} total={checkout.status.total} />;
  }
  if (order.seats.length === 0) {
    return (
      <div className={styles.statePanel}>
        <h1>{t('checkout.noSeats')}</h1>
        <Link to={neoPaths.seats(event.id)} className={styles.buttonPrimary}>
          {t('checkout.toSeats')}
        </Link>
      </div>
    );
  }

  return (
    <div className={styles.checkoutLayout}>
      <form className={styles.checkoutForm} onSubmit={checkout.submit} noValidate>
        <Link to={neoPaths.seats(event.id)} className={styles.backLink}>
          ← {t('checkout.back')}
        </Link>
        <h1 className={styles.eventTitle}>{t('checkout.title')}</h1>
        <h2 className={styles.subTitle}>{t('checkout.contacts')}</h2>
        <CheckoutFields
          idPrefix="neo"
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
          <p className={styles.formError} role="alert">
            {t('checkout.fixErrors')}
          </p>
        )}
        <button type="submit" className={styles.buttonPrimary} disabled={checkout.status.step === 'submitting'}>
          {checkout.status.step === 'submitting' ? t('checkout.submitting') : t('checkout.submit')}
        </button>
        <p className={styles.muted}>{t('checkout.demoNote')}</p>
      </form>

      <aside className={styles.summary} aria-label={t('checkout.summary')}>
        <h2 className={styles.subTitle}>{t('checkout.summary')}</h2>
        <p className={styles.summaryEvent}>{event.title}</p>
        <p className={styles.muted}>
          {facts.date} · {facts.time} · {facts.place}
        </p>
        <ul className={styles.selectedList}>
          {order.seats.map((seat) => (
            <li key={seat.id}>
              <span>
                {t('seats.seat', { row: seat.rowLabel, number: seat.seatNumber })}
                <small>{t(`zone.${seat.zone}`)}</small>
              </span>
              <span>{formatMoney(seat.priceMinor, locale)}</span>
            </li>
          ))}
        </ul>
        <div className={styles.totalRow}>
          <span>{t('seats.total')}</span>
          <strong>{formatMoney(order.total, locale)}</strong>
        </div>
      </aside>
    </div>
  );
}

function NeoSuccess({ event, code, seats, total }: { event: DemoEvent; code: string; seats: readonly Seat[]; total: number }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  const heading = useFocusOnMount<HTMLHeadingElement>();
  return (
    <motion.section
      className={styles.success}
      initial={{ opacity: 0, scale: 0.96, rotateX: 12 }}
      animate={{ opacity: 1, scale: 1, rotateX: 0 }}
      transition={{ duration: 0.7, ease: [0.22, 1, 0.36, 1] }}
      aria-labelledby="neo-success-title"
    >
      <h1 id="neo-success-title" ref={heading} tabIndex={-1} className={styles.eventTitle}>
        {t('success.title')}
      </h1>
      <p className={styles.muted}>{t('success.text')}</p>
      <div className={styles.ticket}>
        <div className={styles.ticketMain}>
          <span className={styles.demoBadge}>{t('demo.badge')}</span>
          <h2>{event.title}</h2>
          <p>
            {facts.date} · {facts.time}
          </p>
          <p>{facts.place}</p>
          <p>{seats.map(seatLabel).join(', ')}</p>
          <p className={styles.ticketTotal}>{formatMoney(total, locale)}</p>
        </div>
        <div className={styles.ticketStub}>
          <DemoQr seed={event.id * 31 + total} label={t('success.qr')} className={styles.qr} />
          <span>{t('success.code')}</span>
          <strong>{code}</strong>
        </div>
      </div>
      <Link to={neoPaths.home} className={styles.buttonGhost}>
        {t('success.again')}
      </Link>
    </motion.section>
  );
}
