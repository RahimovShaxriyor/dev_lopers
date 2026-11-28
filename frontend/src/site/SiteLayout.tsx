import { AnimatePresence, motion } from 'motion/react';
import { Link, useLocation, useOutlet } from 'react-router';
import { useAuth } from '../auth/context';
import { useHashScroll } from '../shared/hooks/useHashScroll';
import { useI18n } from '../shared/i18n/context';
import { LocaleSwitch } from '../shared/ui/LocaleSwitch';
import { paths } from './paths';
import styles from './Site.module.css';

export function SiteLayout() {
  const { t } = useI18n();
  const { session } = useAuth();
  const location = useLocation();
  const outlet = useOutlet();
  useHashScroll();

  return (
    <div className={styles.root}>
      <a className={styles.skip} href="#main">
        {t('nav.skip')}
      </a>
      <header className={styles.header}>
        <Link to={paths.home} className={styles.logo}>
          chipta<span aria-hidden="true">.</span>
        </Link>
        <nav className={styles.nav} aria-label={t('nav.menu')}>
          <Link to={`${paths.home}#events`} className={styles.navOptional}>
            {t('nav.events')}
          </Link>
          {session.status === 'signedIn' ? (
            <Link to={paths.account}>{t('nav.account')}</Link>
          ) : (
            session.status === 'signedOut' && <Link to={paths.login}>{t('nav.login')}</Link>
          )}
        </nav>
        <LocaleSwitch
          className={styles.locales}
          buttonsClassName={styles.localeButtons}
          buttonClassName={styles.localeButton}
          selectClassName={styles.localeSelect}
        />
      </header>

      <AnimatePresence mode="wait" initial={false}>
        <motion.main
          id="main"
          key={location.pathname}
          className={styles.main}
          initial={{ opacity: 0, scale: 1.02 }}
          animate={{ opacity: 1, scale: 1 }}
          exit={{ opacity: 0, scale: 0.98 }}
          transition={{ duration: 0.28, ease: [0.65, 0, 0.35, 1] }}
        >
          {outlet}
        </motion.main>
      </AnimatePresence>

      <footer className={styles.footer}>
        <span className={styles.logo}>
          chipta<span aria-hidden="true">.</span>
        </span>
        <p>{t('footer.about')}</p>
        <p className={styles.footerNote}>{t('footer.rights')}</p>
      </footer>
    </div>
  );
}
