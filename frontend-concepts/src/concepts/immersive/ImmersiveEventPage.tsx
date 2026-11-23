import { motion, useReducedMotion, useScroll, useTransform } from 'motion/react';
import { Link } from 'react-router';
import { useEvent, useEventId } from '../../shared/hooks/useEventData';
import { useEventFacts } from '../../shared/hooks/useEventFacts';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent } from '../../shared/types';
import { Poster } from '../../shared/ui/Poster';
import styles from './Immersive.module.css';
import { ImmersiveError, ImmersiveLoading } from './ImmersiveStates';
import { immersivePaths } from './paths';

export function ImmersiveEventPage() {
  const event = useEvent(useEventId());
  if (event.status === 'loading') {
    return <ImmersiveLoading tall />;
  }
  if (event.status === 'error') {
    return (
      <div className={styles.page}>
        <ImmersiveError error={event.error} retry={event.retry} />
      </div>
    );
  }
  return <Details event={event.data} />;
}

function Details({ event }: { event: DemoEvent }) {
  const { t } = useI18n();
  const facts = useEventFacts(event);
  const reducedMotion = useReducedMotion();
  const { scrollY } = useScroll();
  // the poster moves slower than the page: parallax depth
  const posterY = useTransform(scrollY, [0, 600], [0, 180]);
  const posterScale = useTransform(scrollY, [0, 600], [1.05, 1.2]);

  return (
    <article style={{ ['--accent' as string]: event.palette[0], ['--accent-2' as string]: event.palette[1] }}>
      <header className={styles.eventHero}>
        <motion.div className={styles.eventBackdrop} style={reducedMotion ? undefined : { y: posterY, scale: posterScale }}>
          <Poster event={event} variant="cinema" className={styles.heroPoster} />
        </motion.div>
        <div className={styles.heroShade} aria-hidden="true" />
        <div className={styles.eventHeroContent}>
          <Link to={immersivePaths.home} className={styles.back}>
            ← {t('event.back')}
          </Link>
          <p className={styles.kicker}>{t(`category.${event.category}`)}</p>
          <h1 className={styles.heroTitle}>{event.title}</h1>
          <p className={styles.heroMeta}>
            {facts.date} · {facts.time} · {facts.place}
          </p>
        </div>
      </header>

      <div className={styles.eventBody}>
        <section className={styles.eventMain}>
          <h2 className={styles.blockTitle}>{t('event.about')}</h2>
          <p className={styles.description}>{facts.description}</p>
          <dl className={styles.facts}>
            <div>
              <dt>{t('event.date')}</dt>
              <dd>{facts.date}</dd>
            </div>
            <div>
              <dt>{t('event.time')}</dt>
              <dd>
                {facts.time} <small>{t('event.timezone')}</small>
              </dd>
            </div>
            <div>
              <dt>{t('event.venue')}</dt>
              <dd>{facts.place}</dd>
            </div>
            <div>
              <dt>{t('event.duration')}</dt>
              <dd>{facts.duration}</dd>
            </div>
          </dl>
        </section>
        <aside className={styles.ticketPanel}>
          <h2 className={styles.blockTitle}>{t('event.prices')}</h2>
          <ul className={styles.zones}>
            {facts.zones.map((zone) => (
              <li key={zone.id} data-zone={zone.id}>
                <span>{zone.name}</span>
                <strong>{zone.price}</strong>
              </li>
            ))}
          </ul>
          <Link to={immersivePaths.seats(event.id)} className={styles.button}>
            {t('event.buy')}
          </Link>
        </aside>
      </div>

      {/* on phones the buy button always stays on screen */}
      <div className={styles.stickyBuy}>
        <span>{facts.priceFrom}</span>
        <Link to={immersivePaths.seats(event.id)} className={styles.button}>
          {t('event.buy')}
        </Link>
      </div>
    </article>
  );
}
