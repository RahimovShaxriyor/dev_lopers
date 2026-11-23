import { Link } from 'react-router';
import { EventNotFoundError } from '../../shared/data/eventRepository';
import { useI18n } from '../../shared/i18n/context';
import styles from './Immersive.module.css';
import { immersivePaths } from './paths';

export function ImmersiveLoading({ tall = false }: { tall?: boolean }) {
  const { t } = useI18n();
  return (
    <div className={tall ? styles.loadingTall : styles.loading} role="status" aria-live="polite">
      <span className={styles.spinner} aria-hidden="true" />
      <span>{t('state.loading')}</span>
    </div>
  );
}

export function ImmersiveError({ error, retry }: { error: Error; retry: () => void }) {
  const { t } = useI18n();
  const notFound = error instanceof EventNotFoundError;
  return (
    <div className={styles.statePanel} role="alert">
      <h2>{t(notFound ? 'state.notFound.title' : 'state.error.title')}</h2>
      <p>{t(notFound ? 'state.notFound.text' : 'state.error.text')}</p>
      {notFound ? (
        <Link className={styles.button} to={immersivePaths.home}>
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
