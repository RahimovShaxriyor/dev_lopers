import { Navigate, useNavigate } from 'react-router';
import { mustChangePassword, useAuth } from '../auth/context';
import { useDocumentTitle, useFocusOnMount } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { ChangePasswordForm } from './ChangePasswordForm';
import { paths } from './paths';
import styles from './Site.module.css';
import { useLogout } from './useLogout';

/**
 * Forced change of the password (the first administrator still has the password from .env). Every other page
 * redirects here until it is done; the API itself refuses everything else with 403 PASSWORD_CHANGE_REQUIRED.
 */
export function ChangePasswordPage() {
  const { t } = useI18n();
  const { session } = useAuth();
  const logout = useLogout();
  const navigate = useNavigate();
  const heading = useFocusOnMount<HTMLHeadingElement>();
  useDocumentTitle(`${t('password.forced.title')} — Chipta`);
  if (session.status === 'signedIn' && !mustChangePassword(session)) {
    return <Navigate to={paths.account} replace />; // nothing to force (or already changed)
  }
  return (
    <div className={`${styles.page} ${styles.authPage}`}>
      <div className={styles.checkoutForm}>
        <h1 ref={heading} tabIndex={-1} className={styles.pageTitle}>
          {t('password.forced.title')}
        </h1>
        <p className={styles.muted}>{t('password.forced.text')}</p>
        <ChangePasswordForm onDone={() => navigate(paths.account, { replace: true })} />
        <button type="button" className={styles.linkButton} onClick={logout}>
          {t('account.logout')}
        </button>
      </div>
    </div>
  );
}
