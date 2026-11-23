import { useEffect, useRef, useState, type FormEvent } from 'react';
import { totalPrice } from '../domain/seating';
import type { Seat } from '../types';
import { useBooking } from './context';
import {
  CHECKOUT_FIELDS,
  demoBookingCode,
  EMPTY_FORM,
  validateCheckout,
  type CheckoutErrors,
  type CheckoutForm,
} from './checkoutForm';

export type CheckoutStatus =
  | { step: 'form' }
  | { step: 'submitting' }
  /** The order is kept here: the seat selection itself is cleared after the demo booking. */
  | { step: 'done'; code: string; seats: readonly Seat[]; total: number };

/** Demo "processing" time, so the button state is visible. Nothing is sent anywhere. */
const DEMO_PROCESSING_MS = 900;

/**
 * Checkout form state shared by all concepts. Submitting only simulates a booking: no API call, no payment.
 * {@code idPrefix} must match the one given to CheckoutFields: it is used to focus the first invalid field.
 */
export function useCheckout(eventId: number, orderSeats: readonly Seat[], idPrefix: string) {
  const booking = useBooking();
  const [form, setForm] = useState<CheckoutForm>(EMPTY_FORM);
  const [errors, setErrors] = useState<CheckoutErrors>({});
  const [submitted, setSubmitted] = useState(false);
  const [status, setStatus] = useState<CheckoutStatus>({ step: 'form' });
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);

  // leaving the page during "processing" cancels the demo booking (the selection is kept)
  useEffect(() => () => clearTimeout(timer.current), []);

  const update = <K extends keyof CheckoutForm>(field: K, value: CheckoutForm[K]) => {
    const next = { ...form, [field]: value };
    setForm(next);
    if (submitted) {
      setErrors(validateCheckout(next)); // after the first attempt, errors disappear as soon as they are fixed
    }
  };

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (status.step !== 'form' || orderSeats.length === 0) {
      return;
    }
    setSubmitted(true);
    const found = validateCheckout(form);
    setErrors(found);
    const firstInvalid = CHECKOUT_FIELDS.find((field) => found[field]);
    if (firstInvalid) {
      document.getElementById(`${idPrefix}-${firstInvalid}`)?.focus();
      return;
    }
    const snapshot = [...orderSeats];
    setStatus({ step: 'submitting' });
    timer.current = setTimeout(() => {
      const seed = eventId * 7919 + snapshot.reduce((sum, seat) => sum + seat.id, 0);
      setStatus({ step: 'done', code: demoBookingCode(seed), seats: snapshot, total: totalPrice(snapshot) });
      booking.clear();
    }, DEMO_PROCESSING_MS);
  };

  return { form, errors, status, update, submit, hasErrors: Object.keys(errors).length > 0 };
}
