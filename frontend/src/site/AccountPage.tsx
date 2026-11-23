import { useNavigate } from 'react-router';
import { useAuth } from '../auth/context';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { paths } from './paths';
import styles from './Site.module.css';

export function AccountPage() {
  const { t } = useI18n();
  const { session, logout } = useAuth();
  const navigate = useNavigate();
  useDocumentTitle(`${t('account.title')} — Chipta`);
  if (session.status !== 'signedIn') {
    return null; // RequireAuth shows this page only to a logged-in visitor
  }
  return (
    <div className={`${styles.page} ${styles.authPage}`}>
      <div className={styles.checkoutForm}>
        <h1 className={styles.pageTitle}>{t('account.title')}</h1>
        <dl className={styles.facts}>
          <div>
            <dt>{t('account.email')}</dt>
            <dd>{session.user.email}</dd>
          </div>
          <div>
            <dt>{t('account.roles')}</dt>
            <dd>{session.user.roles.join(', ')}</dd>
          </div>
        </dl>
        <p className={styles.muted}>{t('account.ticketsSoon')}</p>
        <button
          type="button"
          className={styles.buttonGhost}
          onClick={() => void logout().then(() => navigate(paths.home, { replace: true }))}
        >
          {t('account.logout')}
        </button>
      </div>
    </div>
  );
}
