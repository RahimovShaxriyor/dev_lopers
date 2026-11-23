import type { CheckoutErrors, CheckoutForm } from '../booking/checkoutForm';
import { useI18n } from '../i18n/context';

export interface CheckoutFieldClasses {
  field?: string;
  label?: string;
  input?: string;
  hint?: string;
  error?: string;
  checkbox?: string;
}

interface Props {
  form: CheckoutForm;
  errors: CheckoutErrors;
  update: <K extends keyof CheckoutForm>(field: K, value: CheckoutForm[K]) => void;
  classes: CheckoutFieldClasses;
  idPrefix: string;
}

/**
 * The contact fields of checkout, with labels, hints and errors linked for screen readers.
 * Markup is shared; each concept gives its own class names.
 */
export function CheckoutFields({ form, errors, update, classes, idPrefix }: Props) {
  const { t } = useI18n();
  const id = (name: string) => `${idPrefix}-${name}`;
  const describedBy = (name: keyof CheckoutForm, hint = false) =>
    [hint ? id(`${name}-hint`) : null, errors[name] ? id(`${name}-error`) : null].filter(Boolean).join(' ') || undefined;
  const error = (name: keyof CheckoutForm) => {
    const key = errors[name];
    return key ? (
      <span id={id(`${name}-error`)} className={classes.error}>
        {t(key)}
      </span>
    ) : null;
  };

  return (
    <>
      <div className={classes.field}>
        <label className={classes.label} htmlFor={id('name')}>
          {t('checkout.name')}
        </label>
        <input
          id={id('name')}
          className={classes.input}
          autoComplete="name"
          value={form.name}
          onChange={(event) => update('name', event.target.value)}
          aria-invalid={Boolean(errors.name)}
          aria-describedby={describedBy('name')}
        />
        {error('name')}
      </div>
      <div className={classes.field}>
        <label className={classes.label} htmlFor={id('email')}>
          {t('checkout.email')}
        </label>
        <input
          id={id('email')}
          className={classes.input}
          type="email"
          inputMode="email"
          autoComplete="email"
          value={form.email}
          onChange={(event) => update('email', event.target.value)}
          aria-invalid={Boolean(errors.email)}
          aria-describedby={describedBy('email')}
        />
        {error('email')}
      </div>
      <div className={classes.field}>
        <label className={classes.label} htmlFor={id('phone')}>
          {t('checkout.phone')}
        </label>
        <input
          id={id('phone')}
          className={classes.input}
          type="tel"
          inputMode="tel"
          autoComplete="tel"
          value={form.phone}
          onChange={(event) => update('phone', event.target.value)}
          aria-invalid={Boolean(errors.phone)}
          aria-describedby={describedBy('phone', true)}
        />
        <span id={id('phone-hint')} className={classes.hint}>
          {t('checkout.phoneHint')}
        </span>
        {error('phone')}
      </div>
      <div className={classes.field}>
        <label className={classes.checkbox}>
          <input
            id={id('agree')}
            type="checkbox"
            checked={form.agree}
            onChange={(event) => update('agree', event.target.checked)}
            aria-invalid={Boolean(errors.agree)}
            aria-describedby={describedBy('agree')}
          />
          {t('checkout.agree')}
        </label>
        {error('agree')}
      </div>
    </>
  );
}
