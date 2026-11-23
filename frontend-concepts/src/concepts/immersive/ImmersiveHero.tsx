import { lazy, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Link } from 'react-router';
import { formatMoney } from '../../shared/domain/format';
import { hasWebGL } from '../../shared/hooks/useDevice';
import { useEventFacts } from '../../shared/hooks/useEventFacts';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent } from '../../shared/types';
import { Poster } from '../../shared/ui/Poster';
import { Scene3D } from '../../shared/ui/Scene3D';
import styles from './Immersive.module.css';
import { immersivePaths } from './paths';

const StageScene = lazy(() => import('./StageScene'));

/**
 * Full-screen hero with the stage scene. Arrows switch the featured event: poster, colours of the
 * light beams and texts change together, so the visitor feels each event's mood.
 */
export function ImmersiveHero({ events }: { events: readonly DemoEvent[] }) {
  const { t } = useI18n();
  const [index, setIndex] = useState(0);
  const event = events[index];
  if (!event) {
    return null;
  }
  const go = (step: number) => setIndex((current) => (current + step + events.length) % events.length);

  return (
    <section
      className={styles.hero}
      style={{ ['--accent' as string]: event.palette[0], ['--accent-2' as string]: event.palette[1] }}
      aria-roledescription="carousel"
      aria-label={t('immersive.hero.kicker')}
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
          <Poster event={event} variant="cinema" className={styles.heroPosterDim} />
        </motion.div>
      </AnimatePresence>
      <div className={styles.heroScene}>
        <Scene3D scene={StageScene} sceneProps={{ palette: event.palette }} fallback={<StaticBeams />} />
      </div>
      <div className={styles.heroShade} aria-hidden="true" />

      <div className={styles.heroContent}>
        <p className={styles.kicker}>
          {t('immersive.hero.kicker')} · {index + 1}/{events.length}
        </p>
        {/* stays mounted, so screen readers announce every change of the featured event */}
        <p className="visually-hidden" aria-live="polite">
          {event.title}
        </p>
        <AnimatePresence mode="wait">
          <HeroText key={event.id} event={event} />
        </AnimatePresence>
        <div className={styles.heroControls}>
          <button type="button" className={styles.roundButton} onClick={() => go(-1)} aria-label={t('immersive.prev')}>
            ←
          </button>
          <button type="button" className={styles.roundButton} onClick={() => go(1)} aria-label={t('immersive.next')}>
            →
          </button>
          <a href="#events" className={styles.scrollHint}>
            {t('immersive.scroll')} ↓
          </a>
        </div>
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

function HeroText({ event }: { event: DemoEvent }) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  return (
    <motion.div
      className={styles.heroText}
      initial={{ opacity: 0, y: 40 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: -30 }}
      transition={{ duration: 0.6, ease: [0.22, 1, 0.36, 1] }}
    >
      <h1 className={styles.heroTitle}>{event.title}</h1>
      <p className={styles.heroMeta}>
        {facts.date} · {facts.time} · {facts.place}
      </p>
      <div className={styles.heroBuy}>
        <Link to={immersivePaths.seats(event.id)} className={styles.button}>
          {t('immersive.hero.cta')} · {formatMoney(event.minPriceMinor, locale)}+
        </Link>
        <Link to={immersivePaths.event(event.id)} className={styles.buttonGhost}>
          {t('event.details')}
        </Link>
      </div>
    </motion.div>
  );
}
