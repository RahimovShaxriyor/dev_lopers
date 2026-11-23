import { motion } from 'motion/react';
import { Link } from 'react-router';
import { dateParts, formatMoney, formatTime } from '../../shared/domain/format';
import { useEventSearch } from '../../shared/hooks/useEventData';
import { useI18n } from '../../shared/i18n/context';
import { CATEGORIES, type DemoEvent } from '../../shared/types';
import { Poster } from '../../shared/ui/Poster';
import styles from './Luxury.module.css';
import { LuxuryHero } from './LuxuryHero';
import { LuxuryError, LuxuryLoading } from './LuxuryStates';
import { luxuryPaths } from './paths';

export function LuxuryHome() {
  const { t } = useI18n();
  const search = useEventSearch();
  const [featured, ...rest] = search.results;

  return (
    <>
      <LuxuryHero />

      <section id="events" className={styles.section} aria-labelledby="lux-events-title">
        <div className={styles.sectionHead}>
          <h2 id="lux-events-title" className={styles.sectionTitle}>
            {t('home.popular')}
          </h2>
          <label className={styles.search}>
            <span className="visually-hidden">{t('search.label')}</span>
            <input
              type="search"
              value={search.query.text}
              onChange={(event) => search.setText(event.target.value)}
              placeholder={t('search.placeholder')}
            />
          </label>
        </div>
        <div className={styles.tabs} role="group" aria-label={t('home.categories')}>
          {(['all', ...CATEGORIES] as const).map((category) => (
            <button
              key={category}
              type="button"
              className={styles.tab}
              aria-pressed={search.query.category === category}
              onClick={() => search.setCategory(category)}
            >
              {t(`category.${category}`)}
            </button>
          ))}
          {search.events.status === 'success' && (
            <span className={styles.count} aria-live="polite">
              {t('search.results', { count: search.results.length })}
            </span>
          )}
        </div>

        {search.events.status === 'loading' && <LuxuryLoading lines={4} />}
        {search.events.status === 'error' && <LuxuryError error={search.events.error} retry={search.events.retry} />}
        {search.events.status === 'success' && !featured && (
          <div className={styles.statePanel}>
            <h3>{t('search.empty.title')}</h3>
            <p>{t('search.empty.text')}</p>
            <button type="button" className={styles.buttonOutline} onClick={search.reset}>
              {t('search.reset')}
            </button>
          </div>
        )}
        {featured && <FeaturedEvent event={featured} />}
        {rest.length > 0 && (
          <ul className={styles.list}>
            {rest.map((event, index) => (
              <EventRow key={event.id} event={event} index={index} />
            ))}
          </ul>
        )}
      </section>

      <section className={`${styles.section} ${styles.howItWorks}`} aria-labelledby="lux-steps-title">
        <h2 id="lux-steps-title" className={styles.sectionTitle}>
          {t('home.cta.title')}
        </h2>
        <ol className={styles.steps}>
          {(['home.steps.1', 'home.steps.2', 'home.steps.3'] as const).map((key, index) => (
            <motion.li
              key={key}
              initial={{ opacity: 0, y: 24 }}
              whileInView={{ opacity: 1, y: 0 }}
              viewport={{ once: true }}
              transition={{ duration: 0.9, delay: index * 0.12, ease: [0.16, 1, 0.3, 1] }}
            >
              <span className={styles.stepNumber}>{index + 1}</span>
              {t(key)}
            </motion.li>
          ))}
        </ol>
        <a href="#events" className={styles.button}>
          {t('home.cta.button')} <span aria-hidden="true">→</span>
        </a>
      </section>
    </>
  );
}

function FeaturedEvent({ event }: { event: DemoEvent }) {
  const { t, locale } = useI18n();
  return (
    <motion.article
      className={styles.featured}
      initial={{ opacity: 0, y: 30 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true }}
      transition={{ duration: 1, ease: [0.16, 1, 0.3, 1] }}
    >
      <Poster event={event} variant="paper" className={styles.featuredPoster} />
      <div className={styles.featuredBody}>
        <span className={styles.meta}>{t(`category.${event.category}`)}</span>
        <h3 className={styles.featuredTitle}>
          <Link to={luxuryPaths.event(event.id)} className={styles.coverLink}>
            {event.title}
          </Link>
        </h3>
        <p className={styles.meta}>
          {dateParts(event.startsAt, locale).day} {dateParts(event.startsAt, locale).month} · {formatTime(event.startsAt, locale)} ·{' '}
          {event.city[locale]}
        </p>
        <p className={styles.featuredText}>{event.description[locale]}</p>
        <p className={styles.price}>{t('event.from', { price: formatMoney(event.minPriceMinor, locale) })}</p>
      </div>
    </motion.article>
  );
}

function EventRow({ event, index }: { event: DemoEvent; index: number }) {
  const { t, locale } = useI18n();
  const { day, month } = dateParts(event.startsAt, locale);
  return (
    <motion.li
      className={styles.row}
      initial={{ opacity: 0, y: 16 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, margin: '-40px' }}
      transition={{ duration: 0.8, delay: (index % 5) * 0.05, ease: [0.16, 1, 0.3, 1] }}
    >
      <span className={styles.rowDate}>
        <strong>{day}</strong>
        {month}
      </span>
      <span className={styles.rowMain}>
        <Link to={luxuryPaths.event(event.id)} className={styles.coverLink}>
          {event.title}
        </Link>
        <span className={styles.meta}>
          {t(`category.${event.category}`)} · {event.venue}, {event.city[locale]} · {formatTime(event.startsAt, locale)}
        </span>
      </span>
      <span className={styles.rowPrice}>{t('event.from', { price: formatMoney(event.minPriceMinor, locale) })}</span>
      <span className={styles.rowArrow} aria-hidden="true">
        →
      </span>
    </motion.li>
  );
}
