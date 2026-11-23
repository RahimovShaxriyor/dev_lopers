import { Link } from 'react-router';
import { useI18n } from '../shared/i18n/context';
import styles from './ConceptsPage.module.css';

export function NotFoundPage() {
  const { t } = useI18n();
  return (
    <main className={styles.page}>
      <h1 className={styles.title}>404</h1>
      <p className={styles.subtitle}>{t('state.notFound.text')}</p>
      <Link className={styles.open} to="/concepts">
        {t('nav.concepts')}
      </Link>
    </main>
  );
}
