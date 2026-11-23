import { Link } from 'react-router';
import { EventNotFoundError } from '../../shared/data/eventRepository';
import { useI18n } from '../../shared/i18n/context';
import styles from './Neo.module.css';
import { neoPaths } from './paths';

export function NeoLoading({ lines = 3 }: { lines?: number }) {
  const { t } = useI18n();
  return (
    <div className={styles.loading} role="status" aria-live="polite">
      <span className="visually-hidden">{t('state.loading')}</span>
      {Array.from({ length: lines }, (_, index) => (
        <span key={index} className={styles.skeleton} aria-hidden="true" />
      ))}
    </div>
  );
}

/** Not-found gets a link home; any other error gets a retry button. */
export function NeoError({ error, retry }: { error: Error; retry: () => void }) {
  const { t } = useI18n();
  const notFound = error instanceof EventNotFoundError;
  return (
    <div className={styles.statePanel} role="alert">
      <h2>{t(notFound ? 'state.notFound.title' : 'state.error.title')}</h2>
      <p>{t(notFound ? 'state.notFound.text' : 'state.error.text')}</p>
      {notFound ? (
        <Link className={styles.buttonPrimary} to={neoPaths.home}>
          {t('state.backHome')}
        </Link>
      ) : (
        <button type="button" className={styles.buttonPrimary} onClick={retry}>
          {t('state.retry')}
        </button>
      )}
    </div>
  );
}
