import { describe, expect, it } from 'vitest';
import { demoBookingCode, EMPTY_FORM, validateCheckout } from './checkoutForm';

describe('checkout validation', () => {
  it('reports every missing field', () => {
    expect(Object.keys(validateCheckout(EMPTY_FORM)).sort()).toEqual(['agree', 'email', 'name', 'phone']);
  });

  it('accepts a complete form with spaces in the phone number', () => {
    expect(
      validateCheckout({ name: 'Ali Valiyev', email: 'ali@example.uz', phone: '+998 90 123-45-67', agree: true }),
    ).toEqual({});
  });

  it('rejects a short phone and a bad email', () => {
    const errors = validateCheckout({ name: 'Ali', email: 'ali@', phone: '+998 90 123', agree: true });
    expect(errors).toEqual({ email: 'checkout.error.email', phone: 'checkout.error.phone' });
  });

  it('makes demo codes that are clearly marked and stable', () => {
    expect(demoBookingCode(42)).toMatch(/^DEMO-[A-Z2-9]{6}$/);
    expect(demoBookingCode(42)).toBe(demoBookingCode(42));
  });
});
