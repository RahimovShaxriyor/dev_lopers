import { motion, useReducedMotion, useScroll, useTransform } from 'motion/react';
import { useRef } from 'react';
import { Link } from 'react-router';
import { dateParts, formatMoney } from '../../shared/domain/format';
import { useEventSearch } from '../../shared/hooks/useEventData';
import { useI18n } from '../../shared/i18n/context';
import { CATEGORIES, type DemoEvent } from '../../shared/types';
import { Poster } from '../../shared/ui/Poster';
import styles from './Immersive.module.css';
import { ImmersiveHero } from './ImmersiveHero';
import { ImmersiveError, ImmersiveLoading } from './ImmersiveStates';
import { immersivePaths } from './paths';

export function ImmersiveHome() {
  const { t } = useI18n();
  const search = useEventSearch();

  return (
    <>
      {search.events.status === 'success' ? (
        <ImmersiveHero events={search.events.data} />
      ) : search.events.status === 'loading' ? (
        <ImmersiveLoading tall />
      ) : (
        <div className={styles.page}>
          <ImmersiveError error={search.events.error} retry={search.events.retry} />
        </div>
      )}

      <section id="events" className={styles.section} aria-labelledby="imm-events-title">
        <h2 id="imm-events-title" className={styles.sectionTitle}>
          {t('home.popular')}
        </h2>
        <div className={styles.filters}>
          <label className={styles.search}>
            <span className="visually-hidden">{t('search.label')}</span>
            <input
              type="search"
              value={search.query.text}
              onChange={(event) => search.setText(event.target.value)}
              placeholder={t('search.placeholder')}
            />
          </label>
          <div className={styles.pills} role="group" aria-label={t('home.categories')}>
            {(['all', ...CATEGORIES] as const).map((category) => (
              <button
                key={category}
                type="button"
                className={styles.pill}
                aria-pressed={search.query.category === category}
                onClick={() => search.setCategory(category)}
              >
                {t(`category.${category}`)}
              </button>
            ))}
          </div>
          {search.events.status === 'success' && (
            <p className={styles.count} aria-live="polite">
              {t('search.results', { count: search.results.length })}
            </p>
          )}
        </div>

        {search.events.status === 'loading' && <ImmersiveLoading />}
        {search.events.status === 'success' && search.results.length === 0 && (
          <div className={styles.statePanel}>
            <h3>{t('search.empty.title')}</h3>
            <p>{t('search.empty.text')}</p>
            <button type="button" className={styles.buttonGhost} onClick={search.reset}>
              {t('search.reset')}
            </button>
          </div>
        )}
        {search.results.length > 0 && (
          <ul className={styles.deck}>
            {search.results.map((event) => (
              <DepthCard key={event.id} event={event} />
            ))}
          </ul>
        )}
      </section>

      <section className={styles.ctaSection} aria-labelledby="imm-cta-title">
        <h2 id="imm-cta-title" className={styles.ctaTitle}>
          {t('home.cta.title')}
        </h2>
        <ol className={styles.steps}>
          {(['home.steps.1', 'home.steps.2', 'home.steps.3'] as const).map((key, index) => (
            <li key={key}>
              <span>{index + 1}</span>
              {t(key)}
            </li>
          ))}
        </ol>
        <a href="#events" className={styles.button}>
          {t('home.cta.button')}
        </a>
      </section>
    </>
  );
}

/** Cards tilt back and grow as they come into view: they seem to rise out of the page. */
function DepthCard({ event }: { event: DemoEvent }) {
  const { t, locale } = useI18n();
  const ref = useRef<HTMLLIElement>(null);
  const reducedMotion = useReducedMotion();
  const { scrollYProgress } = useScroll({ target: ref, offset: ['start end', 'center center'] });
  const rotateX = useTransform(scrollYProgress, [0, 1], [18, 0]);
  const scale = useTransform(scrollYProgress, [0, 1], [0.88, 1]);
  const opacity = useTransform(scrollYProgress, [0, 0.6], [0.3, 1]);
  const { day, month } = dateParts(event.startsAt, locale);

  return (
    <motion.li
      ref={ref}
      className={styles.depthCard}
      style={
        reducedMotion
          ? { ['--accent' as string]: event.palette[0] }
          : { rotateX, scale, opacity, ['--accent' as string]: event.palette[0] }
      }
    >
      <Poster event={event} variant="cinema" className={styles.depthPoster} />
      <div className={styles.depthShade} aria-hidden="true" />
      <div className={styles.depthBody}>
        <span className={styles.depthDate}>
          {day} {month}
        </span>
        <h3 className={styles.depthTitle}>
          <Link to={immersivePaths.event(event.id)} className={styles.coverLink}>
            {event.title}
          </Link>
        </h3>
        <p className={styles.depthMeta}>
          {t(`category.${event.category}`)} · {event.city[locale]}
        </p>
        <span className={styles.depthPrice}>{t('event.from', { price: formatMoney(event.minPriceMinor, locale) })}</span>
      </div>
    </motion.li>
  );
}
