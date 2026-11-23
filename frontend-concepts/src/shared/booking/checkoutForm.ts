import type { MessageKey } from '../i18n/messages.ru';

export interface CheckoutForm {
  name: string;
  email: string;
  phone: string;
  agree: boolean;
}

/** Order of the fields on the screen (the first invalid one gets the focus). */
export const CHECKOUT_FIELDS = ['name', 'email', 'phone', 'agree'] as const;

export const EMPTY_FORM: CheckoutForm = { name: '', email: '', phone: '+998 ', agree: false };

export type CheckoutErrors = Partial<Record<keyof CheckoutForm, MessageKey>>;

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
/** Uzbek mobile numbers: +998 and 9 digits; spaces and dashes are allowed. */
const PHONE = /^\+998\d{9}$/;

export function validateCheckout(form: CheckoutForm): CheckoutErrors {
  const errors: CheckoutErrors = {};
  if (form.name.trim().length < 2) {
    errors.name = 'checkout.error.name';
  }
  if (!EMAIL.test(form.email.trim())) {
    errors.email = 'checkout.error.email';
  }
  if (!PHONE.test(form.phone.replace(/[\s-]/g, ''))) {
    errors.phone = 'checkout.error.phone';
  }
  if (!form.agree) {
    errors.agree = 'checkout.error.agree';
  }
  return errors;
}

/** Demo booking code like "DEMO-7K2Q9F" - clearly marked, never looks like a real one. */
export function demoBookingCode(seed: number): string {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let value = Math.abs(seed) || 1;
  let code = '';
  for (let i = 0; i < 6; i++) {
    code += alphabet.charAt(value % alphabet.length);
    value = Math.floor(value / alphabet.length) + (i + 1) * 7919;
  }
  return `DEMO-${code}`;
}
