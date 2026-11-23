import { motion } from 'motion/react';
import { useEventSearch } from '../../shared/hooks/useEventData';
import { useI18n } from '../../shared/i18n/context';
import { CATEGORIES } from '../../shared/types';
import styles from './Neo.module.css';
import { NeoEventCard } from './NeoEventCard';
import { NeoHero } from './NeoHero';
import { NeoError, NeoLoading } from './NeoStates';

export function NeoHome() {
  const { t } = useI18n();
  const search = useEventSearch();

  return (
    <>
      <NeoHero />

      <section id="events" className={styles.section} aria-labelledby="neo-events-title">
        <div className={styles.sectionHead}>
          <h2 id="neo-events-title" className={styles.sectionTitle}>
            {t('home.popular')}
          </h2>
          {search.events.status === 'success' && (
            <p className={styles.resultsCount} aria-live="polite">
              {t('search.results', { count: search.results.length })}
            </p>
          )}
        </div>

        <div className={styles.searchPanel}>
          <label className={styles.searchField}>
            <span className="visually-hidden">{t('search.label')}</span>
            <svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20">
              <circle cx="11" cy="11" r="7" fill="none" stroke="currentColor" strokeWidth="2" />
              <path d="m20 20-4-4" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
            </svg>
            <input
              type="search"
              value={search.query.text}
              onChange={(event) => search.setText(event.target.value)}
              placeholder={t('search.placeholder')}
            />
          </label>
          <div id="categories" className={styles.chips} role="group" aria-label={t('home.categories')}>
            {(['all', ...CATEGORIES] as const).map((category) => (
              <button
                key={category}
                type="button"
                className={styles.chip}
                aria-pressed={search.query.category === category}
                onClick={() => search.setCategory(category)}
              >
                {t(`category.${category}`)}
              </button>
            ))}
          </div>
        </div>

        {search.events.status === 'loading' && <NeoLoading lines={4} />}
        {search.events.status === 'error' && <NeoError error={search.events.error} retry={search.events.retry} />}
        {search.events.status === 'success' &&
          (search.results.length === 0 ? (
            <div className={styles.statePanel}>
              <h3>{t('search.empty.title')}</h3>
              <p>{t('search.empty.text')}</p>
              <button type="button" className={styles.buttonGhost} onClick={search.reset}>
                {t('search.reset')}
              </button>
            </div>
          ) : (
            <ul className={styles.cardGrid}>
              {search.results.map((event, index) => (
                <NeoEventCard key={event.id} event={event} index={index} />
              ))}
            </ul>
          ))}
      </section>

      <section className={styles.section} aria-labelledby="neo-cta-title">
        <motion.div
          className={styles.cta}
          initial={{ opacity: 0, scale: 0.97 }}
          whileInView={{ opacity: 1, scale: 1 }}
          viewport={{ once: true }}
          transition={{ duration: 0.7, ease: [0.22, 1, 0.36, 1] }}
        >
          <div>
            <h2 id="neo-cta-title" className={styles.sectionTitle}>
              {t('home.cta.title')}
            </h2>
            <p className={styles.ctaText}>{t('home.cta.text')}</p>
          </div>
          <ol className={styles.steps}>
            {(['home.steps.1', 'home.steps.2', 'home.steps.3'] as const).map((key, index) => (
              <li key={key}>
                <span className={styles.stepNumber}>0{index + 1}</span>
                {t(key)}
              </li>
            ))}
          </ol>
          <a href="#events" className={styles.buttonPrimary}>
            {t('home.cta.button')}
          </a>
        </motion.div>
      </section>
    </>
  );
}
