import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { isApiError } from '../api/ApiError';
import { errorMessage } from '../shared/i18n/errorMessage';
import { useI18n } from '../shared/i18n/context';
import { paths } from './paths';
import styles from './Site.module.css';

export function Loading({ tall = false }: { tall?: boolean }) {
  const { t } = useI18n();
  return (
    <div className={tall ? styles.loadingTall : styles.loading} role="status" aria-live="polite">
      <span className={styles.spinner} aria-hidden="true" />
      <span>{t('state.loading')}</span>
    </div>
  );
}

/** 404 gets a link home; any other error gets its translated message and a retry button. */
export function ErrorPanel({ error, retry }: { error: unknown; retry?: () => void }) {
  const { t } = useI18n();
  const notFound = isApiError(error) && (error.status === 404 || error.status === 400);
  return (
    <div className={styles.statePanel} role="alert">
      <h2>{t(notFound ? 'state.notFound.title' : 'state.error.title')}</h2>
      <p>{notFound ? t('state.notFound.text') : errorMessage(error, t)}</p>
      {notFound || !retry ? (
        <Link className={styles.button} to={paths.home}>
          {t('state.backHome')}
        </Link>
      ) : (
        <button type="button" className={styles.button} onClick={retry}>
          {t('state.retry')}
        </button>
      )}
    </div>
  );
}

/** Wraps an inner page with the standard padding. */
export function PageShell({ children }: { children: ReactNode }) {
  return <div className={styles.page}>{children}</div>;
}
