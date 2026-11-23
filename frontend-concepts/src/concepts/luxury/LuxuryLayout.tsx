import { AnimatePresence, motion } from 'motion/react';
import { Link, useLocation, useOutlet } from 'react-router';
import { useHashScroll } from '../../shared/hooks/useHashScroll';
import { useDocumentTitle } from '../../shared/hooks/usePageChrome';
import { useI18n } from '../../shared/i18n/context';
import { LocaleSwitch } from '../../shared/ui/LocaleSwitch';
import styles from './Luxury.module.css';
import { luxuryPaths } from './paths';

export function LuxuryLayout() {
  const { t } = useI18n();
  const location = useLocation();
  const outlet = useOutlet();
  useHashScroll();
  useDocumentTitle(`${t('concepts.luxury.name')} — Chipta (${t('demo.badge')})`);

  return (
    <div className={styles.root}>
      <a className={styles.skip} href="#lux-main">
        {t('nav.skip')}
      </a>
      <header className={styles.header}>
        <nav className={styles.nav} aria-label={t('nav.menu')}>
          <Link to={`${luxuryPaths.home}#events`}>{t('nav.events')}</Link>
          <Link to="/concepts">{t('nav.concepts')}</Link>
        </nav>
        <Link to={luxuryPaths.home} className={styles.logo}>
          Chipta
          <span className={styles.demo}>{t('demo.badge')}</span>
        </Link>
        <LocaleSwitch className={styles.locales} buttonClassName={styles.localeButton} />
      </header>

      <AnimatePresence mode="wait" initial={false}>
        <motion.main
          id="lux-main"
          key={location.pathname}
          className={styles.main}
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.45, ease: [0.4, 0, 0.2, 1] }}
        >
          {outlet}
        </motion.main>
      </AnimatePresence>

      <footer className={styles.footer}>
        <span className={styles.footerLogo}>Chipta</span>
        <p>{t('footer.about')}</p>
        {/* always visible, also on phones where the header navigation is hidden */}
        <Link to="/concepts" className={styles.footerLink}>
          ← {t('nav.concepts')}
        </Link>
        <p className={styles.footerNote}>
          {t('footer.rights')} · {t('demo.notice')}
        </p>
      </footer>
    </div>
  );
}
