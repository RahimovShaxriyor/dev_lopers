import { useId, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/context';
import { useI18n } from '../shared/i18n/context';
import { errorMessage } from '../shared/i18n/errorMessage';
import type { MessageKey } from '../shared/i18n/messages.ru';
import styles from './Site.module.css';

const MIN_PASSWORD = 8;

type Field = 'current' | 'next' | 'repeat';

/**
 * Change of the password (POST /auth/change-password). The current session gets new tokens, every other session
 * ends. Used on the account page and on the forced change of the first administrator.
 */
export function ChangePasswordForm({ onDone }: { onDone?: () => void }) {
  const { t } = useI18n();
  const auth = useAuth();
  const id = useId();
  const [values, setValues] = useState<Record<Field, string>>({ current: '', next: '', repeat: '' });
  const [errors, setErrors] = useState<Partial<Record<Field, MessageKey>>>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const fieldId = (field: Field) => `${id}-${field}`;

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const found: Partial<Record<Field, MessageKey>> = {};
    if (!values.current) {
      found.current = 'password.error.current';
    }
    if (values.next.length < MIN_PASSWORD) {
      found.next = 'auth.error.password';
    } else if (values.next === values.current) {
      found.next = 'error.PASSWORD_UNCHANGED';
    }
    if (values.repeat !== values.next) {
      found.repeat = 'password.error.repeat';
    }
    setErrors(found);
    setServerError(null);
    setDone(false);
    const first = (['current', 'next', 'repeat'] as const).find((field) => found[field]);
    if (first) {
      document.getElementById(fieldId(first))?.focus();
      return;
    }
    setBusy(true);
    try {
      await auth.changePassword(values.current, values.next);
      setValues({ current: '', next: '', repeat: '' });
      setDone(true);
      onDone?.();
    } catch (error) {
      setServerError(errorMessage(error, t));
    } finally {
      setBusy(false);
    }
  };

  const input = (field: Field, label: MessageKey, autoComplete: string, hint?: MessageKey) => (
    <div className={styles.field}>
      <label className={styles.fieldLabel} htmlFor={fieldId(field)}>
        {t(label)}
      </label>
      <input
        id={fieldId(field)}
        className={styles.input}
        type="password"
        autoComplete={autoComplete}
        value={values[field]}
        onChange={(event) => setValues((current) => ({ ...current, [field]: event.target.value }))}
        aria-invalid={Boolean(errors[field])}
        aria-describedby={[hint ? `${fieldId(field)}-hint` : '', errors[field] ? `${fieldId(field)}-error` : ''].join(' ').trim() || undefined}
      />
      {hint && (
        <span id={`${fieldId(field)}-hint`} className={styles.fieldHint}>
          {t(hint)}
        </span>
      )}
      {errors[field] && (
        <span id={`${fieldId(field)}-error`} className={styles.fieldError}>
          {t(errors[field])}
        </span>
      )}
    </div>
  );

  return (
    <form className={styles.passwordForm} onSubmit={submit} noValidate>
      {input('current', 'password.current', 'current-password')}
      {input('next', 'password.new', 'new-password', 'auth.passwordHint')}
      {input('repeat', 'password.repeat', 'new-password')}
      {serverError && (
        <p className={styles.fieldError} role="alert">
          {serverError}
        </p>
      )}
      <p className={styles.muted} role="status">
        {done ? t('password.changed') : ''}
      </p>
      <button type="submit" className={styles.button} disabled={busy}>
        {busy ? t('auth.submitting') : t('password.submit')}
      </button>
    </form>
  );
}
