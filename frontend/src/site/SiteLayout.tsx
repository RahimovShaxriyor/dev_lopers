import { AnimatePresence, m } from 'motion/react';
import { useEffect, useRef, useState } from 'react';
import { Link, Navigate, useLocation, useOutlet } from 'react-router';
import { mustChangePassword, useAuth } from '../auth/context';
import { useHashScroll } from '../shared/hooks/useHashScroll';
import { useI18n } from '../shared/i18n/context';
import { LocaleSwitch } from '../shared/ui/LocaleSwitch';
import { paths } from './paths';
import styles from './Site.module.css';

/** Time for the new page to set its title before it is announced. */
const ANNOUNCE_DELAY_MS = 500;

export function SiteLayout() {
  const { t } = useI18n();
  const { session } = useAuth();
  const location = useLocation();
  const outlet = useOutlet();
  const [announcement, setAnnouncement] = useState('');
  useHashScroll();

  // the first administrator must change the password before anything else (the API refuses all other calls)
  const forcePasswordChange = mustChangePassword(session) && location.pathname !== paths.changePassword;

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
        <LocaleSwitch className={styles.locales} buttonClassName={styles.localeButton} />
      </header>

      <AnimatePresence mode="wait" initial={false}>
        <m.main
          id="main"
          tabIndex={-1}
          key={location.pathname}
          className={styles.main}
          initial={{ opacity: 0, scale: 1.02 }}
          animate={{ opacity: 1, scale: 1 }}
          exit={{ opacity: 0, scale: 0.98 }}
          transition={{ duration: 0.4, ease: [0.65, 0, 0.35, 1] }}
        >
          {/* "default" is the page the visitor opened: focus moves only after a navigation inside the site */}
          {location.key !== 'default' && <RouteFocus onArrive={setAnnouncement} />}
          {forcePasswordChange ? <Navigate to={paths.changePassword} replace /> : outlet}
        </m.main>
      </AnimatePresence>
      <p className="visually-hidden" role="status" aria-live="polite">
        {announcement}
      </p>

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

/**
 * After a navigation the focus would stay on a link that no longer exists: it moves to the new page (main), and the
 * page title is announced. A page that focuses its own heading (success, checkout step) does that after this.
 */
function RouteFocus({ onArrive }: { onArrive: (title: string) => void }) {
  const marker = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    marker.current?.closest('main')?.focus({ preventScroll: true });
    const timer = setTimeout(() => onArrive(document.title), ANNOUNCE_DELAY_MS);
    return () => clearTimeout(timer);
  }, [onArrive]);
  return <span ref={marker} hidden />;
}
