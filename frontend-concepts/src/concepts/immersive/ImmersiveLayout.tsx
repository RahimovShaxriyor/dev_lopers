import { AnimatePresence, motion } from 'motion/react';
import { Link, useLocation, useOutlet } from 'react-router';
import { useHashScroll } from '../../shared/hooks/useHashScroll';
import { useDocumentTitle } from '../../shared/hooks/usePageChrome';
import { useI18n } from '../../shared/i18n/context';
import { LocaleSwitch } from '../../shared/ui/LocaleSwitch';
import styles from './Immersive.module.css';
import { immersivePaths } from './paths';

export function ImmersiveLayout() {
  const { t } = useI18n();
  const location = useLocation();
  const outlet = useOutlet();
  useHashScroll();
  useDocumentTitle(`${t('concepts.immersive.name')} — Chipta (${t('demo.badge')})`);

  return (
    <div className={styles.root}>
      <a className={styles.skip} href="#imm-main">
        {t('nav.skip')}
      </a>
      <header className={styles.header}>
        <Link to={immersivePaths.home} className={styles.logo}>
          chipta<span aria-hidden="true">.</span>
        </Link>
        <span className={styles.demo}>{t('demo.badge')}</span>
        <nav className={styles.nav} aria-label={t('nav.menu')}>
          <Link to={`${immersivePaths.home}#events`}>{t('nav.events')}</Link>
          <Link to="/concepts">{t('nav.concepts')}</Link>
        </nav>
        <LocaleSwitch className={styles.locales} buttonClassName={styles.localeButton} />
      </header>

      <AnimatePresence mode="wait" initial={false}>
        <motion.main
          id="imm-main"
          key={location.pathname}
          className={styles.main}
          initial={{ opacity: 0, scale: 1.02 }}
          animate={{ opacity: 1, scale: 1 }}
          exit={{ opacity: 0, scale: 0.98 }}
          transition={{ duration: 0.5, ease: [0.65, 0, 0.35, 1] }}
        >
          {outlet}
        </motion.main>
      </AnimatePresence>

      <footer className={styles.footer}>
        <span className={styles.logo}>
          chipta<span aria-hidden="true">.</span>
        </span>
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
