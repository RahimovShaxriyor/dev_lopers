import { Link } from 'react-router';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { paths } from './paths';
import styles from './Site.module.css';

export function NotFoundPage() {
  const { t } = useI18n();
  useDocumentTitle(`404 — Chipta`);
  return (
    <div className={styles.page}>
      <div className={styles.statePanel}>
        <h1>{t('state.notFound.title')}</h1>
        <p>{t('state.notFound.text')}</p>
        <Link to={paths.home} className={styles.button}>
          {t('state.backHome')}
        </Link>
      </div>
    </div>
  );
}
