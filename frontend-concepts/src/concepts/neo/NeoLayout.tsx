import { AnimatePresence, motion } from 'motion/react';
import { Link, useLocation, useOutlet } from 'react-router';
import { useHashScroll } from '../../shared/hooks/useHashScroll';
import { useDocumentTitle } from '../../shared/hooks/usePageChrome';
import { useI18n } from '../../shared/i18n/context';
import { LocaleSwitch } from '../../shared/ui/LocaleSwitch';
import styles from './Neo.module.css';
import { neoPaths } from './paths';

export function NeoLayout() {
  const { t } = useI18n();
  const location = useLocation();
  const outlet = useOutlet();
  useHashScroll();
  useDocumentTitle(`${t('concepts.neo.name')} — Chipta (${t('demo.badge')})`);

  return (
    <div className={styles.root}>
      <a className={styles.skip} href="#neo-main">
        {t('nav.skip')}
      </a>
      <header className={styles.header}>
        <Link to={neoPaths.home} className={styles.logo} aria-label="Chipta">
          <span className={styles.logoMark} aria-hidden="true" />
          Chipta
          <span className={styles.demoBadge}>{t('demo.badge')}</span>
        </Link>
        <nav className={styles.nav} aria-label={t('nav.menu')}>
          <Link to={`${neoPaths.home}#events`}>{t('nav.events')}</Link>
          <Link to={`${neoPaths.home}#categories`}>{t('nav.categories')}</Link>
          <Link to="/concepts">{t('nav.concepts')}</Link>
        </nav>
        <LocaleSwitch className={styles.locales} buttonClassName={styles.localeButton} />
      </header>

      <AnimatePresence mode="wait" initial={false}>
        <motion.main
          id="neo-main"
          key={location.pathname}
          className={styles.main}
          initial={{ opacity: 0, y: 12, filter: 'blur(6px)' }}
          animate={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
          exit={{ opacity: 0, y: -8, filter: 'blur(6px)' }}
          transition={{ duration: 0.35, ease: [0.22, 1, 0.36, 1] }}
        >
          {outlet}
        </motion.main>
      </AnimatePresence>

      <footer className={styles.footer}>
        <div>
          <strong>Chipta</strong>
          <p>{t('footer.about')}</p>
        </div>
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
