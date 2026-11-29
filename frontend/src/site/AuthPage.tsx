import { useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { safeNext } from '../auth/safeNext';
import { useAuth } from '../auth/context';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { errorMessage } from '../shared/i18n/errorMessage';
import type { MessageKey } from '../shared/i18n/messages.ru';
import { paths } from './paths';
import styles from './Site.module.css';

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const MIN_PASSWORD = 8;

/** Login and registration: the same form, different action. Afterwards the visitor goes back to ?next. */
export function AuthPage({ mode }: { mode: 'login' | 'register' }) {
  const { t } = useI18n();
  const auth = useAuth();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const next = safeNext(params.get('next'));
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<{ email?: MessageKey; password?: MessageKey }>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const title = mode === 'login' ? t('auth.login.title') : t('auth.register.title');
  useDocumentTitle(`${title} — Chipta`);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const found: typeof errors = {};
    if (!EMAIL.test(email.trim())) {
      found.email = 'auth.error.email';
    }
    if (password.length < MIN_PASSWORD) {
      found.password = 'auth.error.password';
    }
    setErrors(found);
    setServerError(null);
    if (found.email || found.password) {
      document.getElementById(found.email ? 'auth-email' : 'auth-password')?.focus();
      return;
    }
    setBusy(true);
    try {
      await (mode === 'login' ? auth.login(email.trim(), password) : auth.register(email.trim(), password));
      navigate(next, { replace: true });
    } catch (error) {
      setServerError(errorMessage(error, t));
      setBusy(false);
    }
  };

  const switchLink = `${mode === 'login' ? paths.register : paths.login}${params.has('next') ? `?next=${encodeURIComponent(next)}` : ''}`;

  return (
    <div className={`${styles.page} ${styles.authPage}`}>
      <form className={styles.checkoutForm} onSubmit={submit} noValidate>
        <h1 className={styles.pageTitle}>{title}</h1>
        {params.has('next') && <p className={styles.muted}>{t('auth.loginToBook')}</p>}
        <div className={styles.field}>
          <label className={styles.fieldLabel} htmlFor="auth-email">
            {t('auth.email')}
          </label>
          <input
            id="auth-email"
            className={styles.input}
            type="email"
            inputMode="email"
            autoComplete="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            aria-invalid={Boolean(errors.email)}
            aria-describedby={errors.email ? 'auth-email-error' : undefined}
          />
          {errors.email && (
            <span id="auth-email-error" className={styles.fieldError}>
              {t(errors.email)}
            </span>
          )}
        </div>
        <div className={styles.field}>
          <label className={styles.fieldLabel} htmlFor="auth-password">
            {t('auth.password')}
          </label>
          <input
            id="auth-password"
            className={styles.input}
            type="password"
            autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            aria-invalid={Boolean(errors.password)}
            aria-describedby={['auth-password-hint', errors.password ? 'auth-password-error' : ''].join(' ').trim()}
          />
          <span id="auth-password-hint" className={styles.fieldHint}>
            {t('auth.passwordHint')}
          </span>
          {errors.password && (
            <span id="auth-password-error" className={styles.fieldError}>
              {t(errors.password)}
            </span>
          )}
        </div>
        {serverError && (
          <p className={styles.fieldError} role="alert">
            {serverError}
          </p>
        )}
        <button type="submit" className={styles.button} disabled={busy}>
          {busy ? t('auth.submitting') : mode === 'login' ? t('auth.login.submit') : t('auth.register.submit')}
        </button>
        <Link to={switchLink} className={styles.back}>
          {mode === 'login' ? t('auth.toRegister') : t('auth.toLogin')}
        </Link>
      </form>
    </div>
  );
}

export function LoginPage() {
  return <AuthPage mode="login" />;
}

export function RegisterPage() {
  return <AuthPage mode="register" />;
}
