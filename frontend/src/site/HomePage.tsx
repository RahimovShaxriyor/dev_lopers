import { m, useReducedMotion } from 'motion/react';
import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import type { EventDto, SeatSummaryDto } from '../api/types';
import { cardFacts, categoryOf, eventImages } from '../shared/domain/afisha';
import { dateParts, formatMoney, formatTime } from '../shared/domain/format';
import { paletteFor } from '../shared/domain/palette';
import { filterEvents, upcomingEvents } from '../shared/domain/search';
import { useEvents, useSeatSummaries } from '../shared/hooks/useApiData';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { EventImage } from '../shared/ui/EventImage';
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
  // one call for all cards (not per search keystroke); while it loads or after an error the cards show no price/badges
  const allIds = useMemo(() => all.map((event) => event.id), [all]);
  const summaries = useSeatSummaries(allIds);
  const summaryById = useMemo(
    () => new Map(summaries.status === 'success' ? summaries.data.map((summary) => [summary.eventId, summary]) : []),
    [summaries],
  );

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
                <EventCard key={event.id} event={event} summary={summaryById.get(event.id)} />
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

/** The grid is one column on phones (≤767px), otherwise columns of about 300-400px. */
const CARD_SIZES = '(max-width: 767px) 100vw, 400px';

/** A photo card: fades in once when it comes into view (no movement; nothing with reduced motion). */
function EventCard({ event, summary }: { event: EventDto; summary: SeatSummaryDto | undefined }) {
  const { t, locale } = useI18n();
  const reducedMotion = useReducedMotion();
  const { day, month } = dateParts(event.startsAt, locale);
  const palette = paletteFor(event.id);
  const images = eventImages(event.imageUrl);
  const category = categoryOf(event.category);
  const facts = cardFacts(event.ageLimit, summary);
  const place = event.city ? `${event.venue} · ${event.city}` : event.venue;

  return (
    <m.li
      className={styles.depthCard}
      style={{ ['--accent' as string]: palette[0] }}
      {...(reducedMotion
        ? {}
        : {
            initial: { opacity: 0 },
            whileInView: { opacity: 1 },
            viewport: { once: true, amount: 0.15 },
            transition: { duration: 0.5 },
          })}
    >
      <EventImage
        seed={event.id}
        palette={palette}
        src={images?.card ?? null}
        {...(images?.small ? { srcSet: `${images.small} 400w, ${images.card} 800w`, sizes: CARD_SIZES } : {})}
        className={styles.depthPoster}
      />
      <div className={styles.depthShade} aria-hidden="true" />
      {(facts.adult || facts.availability) && (
        <div className={styles.cardBadges}>
          {facts.adult && <span className={styles.cardBadge}>18+</span>}
          {facts.availability === 'FEW' && <span className={styles.cardBadge}>{t('badge.fewSeats')}</span>}
          {facts.availability === 'SOLD_OUT' && (
            <span className={`${styles.cardBadge} ${styles.cardBadgeMuted}`}>{t('badge.soldOut')}</span>
          )}
        </div>
      )}
      <div className={styles.depthBody}>
        <div className={styles.cardChips}>
          <span className={styles.depthDate}>
            {day} {month} · {formatTime(event.startsAt, locale)}
          </span>
          {category && <span className={styles.cardCategory}>{t(`category.${category}`)}</span>}
        </div>
        <h3 className={styles.depthTitle}>
          <Link to={paths.event(event.id)} className={styles.coverLink}>
            {event.title}
          </Link>
        </h3>
        <p className={styles.depthMeta}>{place}</p>
        {facts.priceMinor !== null && (
          <p className={styles.cardPrice}>
            {t('event.from', { price: formatMoney(facts.priceMinor, locale, facts.currency) })}
          </p>
        )}
      </div>
    </m.li>
  );
}

