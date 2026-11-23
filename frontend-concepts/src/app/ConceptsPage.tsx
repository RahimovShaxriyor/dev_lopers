import { motion } from 'motion/react';
import { Link } from 'react-router';
import { CONCEPTS } from '../concepts/registry';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { LocaleSwitch } from '../shared/ui/LocaleSwitch';
import styles from './ConceptsPage.module.css';

/** Neutral page for choosing and comparing the three concepts. */
export function ConceptsPage() {
  const { t } = useI18n();
  useDocumentTitle(`${t('concepts.title')} (${t('demo.badge')})`);
  return (
    <main className={styles.page}>
      <header className={styles.header}>
        <span className={styles.brand}>Chipta</span>
        <span className={styles.demo}>{t('demo.badge')}</span>
        <LocaleSwitch className={styles.locales} buttonClassName={styles.locale} />
      </header>
      <h1 className={styles.title}>{t('concepts.title')}</h1>
      <p className={styles.subtitle}>{t('concepts.subtitle')}</p>
      <p className={styles.notice}>{t('demo.notice')}</p>

      <ol className={styles.grid}>
        {CONCEPTS.map((concept, index) => (
          <motion.li
            key={concept.slug}
            className={styles.card}
            initial={{ opacity: 0, y: 24 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.6, delay: 0.08 * index, ease: [0.22, 1, 0.36, 1] }}
          >
            <div
              className={styles.preview}
              style={{
                background: `linear-gradient(135deg, ${concept.swatch[0]} 0%, ${concept.swatch[0]} 45%, ${concept.swatch[1]} 75%, ${concept.swatch[2]} 100%)`,
              }}
              aria-hidden="true"
            >
              <span className={styles.number}>0{index + 1}</span>
            </div>
            <div className={styles.body}>
              <h2 className={styles.name}>{t(concept.name)}</h2>
              <p className={styles.text}>{t(concept.description)}</p>
              <Link
                className={styles.open}
                to={`/concept/${concept.slug}`}
                onMouseEnter={() => void concept.load()}
                onFocus={() => void concept.load()}
              >
                {t('concepts.open')} <span aria-hidden="true">→</span>
              </Link>
            </div>
          </motion.li>
        ))}
      </ol>
    </main>
  );
}
