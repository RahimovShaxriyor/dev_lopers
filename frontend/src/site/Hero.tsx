import { lazy, useState, type ReactNode } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Link } from 'react-router';
import type { EventDto } from '../api/types';
import { hasWebGL, usePrefersReducedMotion } from '../shared/hooks/useDevice';
import { useEventFacts } from '../shared/hooks/useEventFacts';
import { useI18n } from '../shared/i18n/context';
import { Poster } from '../shared/ui/Poster';
import { Scene3D } from '../shared/ui/Scene3D';
import { paths } from './paths';
import styles from './Site.module.css';

const StageScene = lazy(() => import('./StageScene'));

/** How many upcoming events the hero cycles through. */
const FEATURED = 8;

/**
 * Full-screen hero with the 3D stage. Arrows switch the featured event: poster, light colours and texts
 * change together, so each event has its own mood.
 */
export function Hero({ events }: { events: readonly EventDto[] }) {
  const { t } = useI18n();
  const featured = events.slice(0, FEATURED);
  const [index, setIndex] = useState(0);
  const event = featured[index % Math.max(featured.length, 1)];
  if (!event) {
    return <EmptyHero />;
  }
  const go = (step: number) => setIndex((current) => (current + step + featured.length) % featured.length);

  return (
    <HeroFrame event={event}>
      <p className={styles.kicker}>
        {t('hero.kicker')} · {index + 1}/{featured.length}
      </p>
      {/* stays mounted, so screen readers announce every change of the featured event */}
      <p className="visually-hidden" aria-live="polite">
        {event.title}
      </p>
      <AnimatePresence mode="wait">
        <HeroText key={event.id} event={event} />
      </AnimatePresence>
      <div className={styles.heroControls}>
        {featured.length > 1 && (
          <>
            <button type="button" className={styles.roundButton} onClick={() => go(-1)} aria-label={t('hero.prev')}>
              ←
            </button>
            <button type="button" className={styles.roundButton} onClick={() => go(1)} aria-label={t('hero.next')}>
              →
            </button>
          </>
        )}
        <a href="#events" className={styles.scrollHint}>
          {t('hero.scroll')} ↓
        </a>
      </div>
    </HeroFrame>
  );
}

function HeroFrame({ event, children }: { event: EventDto; children: ReactNode }) {
  const { palette } = useEventFacts(event);
  const { t } = useI18n();
  const [paused, setPaused] = useState(false);
  const reducedMotion = usePrefersReducedMotion();
  return (
    <section
      className={styles.hero}
      style={{ ['--accent' as string]: palette[0], ['--accent-2' as string]: palette[1] }}
      aria-roledescription="carousel"
      aria-label={event.title}
      data-paused={paused || reducedMotion}
    >
      <AnimatePresence mode="sync">
        <motion.div
          key={event.id}
          className={styles.heroBackdrop}
          initial={{ opacity: 0, scale: 1.08 }}
          animate={{ opacity: 1, scale: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 1.1, ease: [0.65, 0, 0.35, 1] }}
        >
          <Poster seed={event.id} palette={palette} className={styles.heroPosterDim} />
        </motion.div>
      </AnimatePresence>
      <div className={styles.heroScene}>
        <Scene3D scene={StageScene} sceneProps={{ palette }} paused={paused} fallback={<StaticBeams />} />
      </div>
      <div className={styles.heroShade} aria-hidden="true" />
      <div className={styles.heroContent}>{children}</div>
      <button className={styles.sceneToggle} type="button" disabled={reducedMotion}
        aria-pressed={paused || reducedMotion} onClick={() => setPaused((value) => !value)}>
        {t(reducedMotion ? 'hero.motionReduced' : paused ? 'hero.motionPlay' : 'hero.motionPause')}
      </button>
    </section>
  );
}

/** No published events yet: the stage still sets the mood, with an honest message. */
function EmptyHero() {
  const { t } = useI18n();
  return (
    <section className={styles.hero} aria-labelledby="hero-empty">
      <div className={styles.heroScene}>
        <StaticBeams />
      </div>
      <div className={styles.heroShade} aria-hidden="true" />
      <div className={styles.heroContent}>
        <h1 id="hero-empty" className={styles.heroTitle}>
          {t('events.none.title')}
        </h1>
        <p className={styles.heroMeta}>{t('events.none.text')}</p>
      </div>
    </section>
  );
}

/** Without WebGL (and on phones): light beams drawn with CSS gradients. */
function StaticBeams() {
  const { t } = useI18n();
  return (
    <div className={styles.staticBeams} aria-hidden={hasWebGL()}>
      {[-28, -12, 4, 20, 34].map((angle) => (
        <span key={angle} className={styles.staticBeam} style={{ ['--angle' as string]: `${angle}deg` }} />
      ))}
      {!hasWebGL() && <p className={styles.staticCaption}>{t('webgl.fallback')}</p>}
    </div>
  );
}

function HeroText({ event }: { event: EventDto }) {
  const { t } = useI18n();
  const facts = useEventFacts(event);
  return (
    <motion.div
      className={styles.heroText}
      initial={{ opacity: 0, y: 40 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: -30 }}
      transition={{ duration: 0.6, ease: [0.22, 1, 0.36, 1] }}
    >
      <h1 className={`${styles.heroTitle} ${event.title.length > 24 ? styles.heroTitleLong : ''}`}>{event.title}</h1>
      <p className={styles.heroMeta}>
        {facts.date} · {facts.time} · {facts.venue}
      </p>
      <div className={styles.heroBuy}>
        <Link to={paths.seats(event.id)} className={styles.button}>
          {t('hero.cta')}
        </Link>
        <Link to={paths.event(event.id)} className={styles.buttonGhost}>
          {t('event.details')}
        </Link>
      </div>
    </motion.div>
  );
}
