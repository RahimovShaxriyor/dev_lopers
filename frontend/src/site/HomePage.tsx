import { m, useReducedMotion, useScroll, useTransform } from 'motion/react';
import { useMemo, useRef, useState } from 'react';
import { Link } from 'react-router';
import type { EventDto } from '../api/types';
import { dateParts, formatTime } from '../shared/domain/format';
import { paletteFor } from '../shared/domain/palette';
import { filterEvents, upcomingEvents } from '../shared/domain/search';
import { useEvents } from '../shared/hooks/useApiData';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { Poster } from '../shared/ui/Poster';
import { Hero } from './Hero';
import { paths } from './paths';
import styles from './Site.module.css';
import { ErrorPanel, Loading } from './States';

export function HomePage() {
  const { t } = useI18n();
  const events = useEvents();
  const [text, setText] = useState('');
  useDocumentTitle(`Chipta — ${t('nav.events')}`);

  const all = useMemo(() => (events.status === 'success' ? filterEvents(upcomingEvents(events.data), '') : []), [events]);
  const results = useMemo(() => filterEvents(all, text), [all, text]);

  return (
    <>
      {events.status === 'success' && <Hero events={all} />}
      {events.status === 'loading' && <Loading tall />}
      {events.status === 'error' && (
        <div className={styles.page}>
          <ErrorPanel error={events.error} retry={events.retry} />
        </div>
      )}

      {events.status === 'success' && all.length > 0 && (
        <section id="events" className={styles.section} aria-labelledby="events-title">
          <h2 id="events-title" className={styles.sectionTitle}>
            {t('home.popular')}
          </h2>
          <div className={styles.filters}>
            <label className={styles.search}>
              <span className="visually-hidden">{t('search.label')}</span>
              <input
                type="search"
                value={text}
                onChange={(event) => setText(event.target.value)}
                placeholder={t('search.placeholder')}
              />
            </label>
            <p className={styles.count} aria-live="polite">
              {t('search.results', { count: results.length })}
            </p>
          </div>
          {results.length === 0 ? (
            <div className={styles.statePanel}>
              <h3>{t('search.empty.title')}</h3>
              <p>{t('search.empty.text')}</p>
              <button type="button" className={styles.buttonGhost} onClick={() => setText('')}>
                {t('search.reset')}
              </button>
            </div>
          ) : (
            <ul className={styles.deck}>
              {results.map((event) => (
                <DepthCard key={event.id} event={event} />
              ))}
            </ul>
          )}
        </section>
      )}

      <section className={styles.ctaSection} aria-labelledby="cta-title">
        <h2 id="cta-title" className={styles.ctaTitle}>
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
        {all.length > 0 && (
          <a href="#events" className={styles.button}>
            {t('home.cta.button')}
          </a>
        )}
      </section>
    </>
  );
}

/** Cards tilt back and grow as they come into view: they seem to rise out of the page. */
function DepthCard({ event }: { event: EventDto }) {
  const { locale } = useI18n();
  const ref = useRef<HTMLLIElement>(null);
  const reducedMotion = useReducedMotion();
  const { scrollYProgress } = useScroll({ target: ref, offset: ['start end', 'center center'] });
  const rotateX = useTransform(scrollYProgress, [0, 1], [18, 0]);
  const scale = useTransform(scrollYProgress, [0, 1], [0.88, 1]);
  const opacity = useTransform(scrollYProgress, [0, 0.6], [0.3, 1]);
  const { day, month } = dateParts(event.startsAt, locale);
  const palette = paletteFor(event.id);

  return (
    <m.li
      ref={ref}
      className={styles.depthCard}
      style={
        reducedMotion
          ? { ['--accent' as string]: palette[0] }
          : { rotateX, scale, opacity, ['--accent' as string]: palette[0] }
      }
    >
      <Poster seed={event.id} palette={palette} className={styles.depthPoster} />
      <div className={styles.depthShade} aria-hidden="true" />
      <div className={styles.depthBody}>
        <span className={styles.depthDate}>
          {day} {month} · {formatTime(event.startsAt, locale)}
        </span>
        <h3 className={styles.depthTitle}>
          <Link to={paths.event(event.id)} className={styles.coverLink}>
            {event.title}
          </Link>
        </h3>
        <p className={styles.depthMeta}>{event.venue}</p>
      </div>
    </m.li>
  );
}
