import { lazy, useMemo } from 'react';
import { motion } from 'motion/react';
import { useI18n } from '../../shared/i18n/context';
import { Scene3D } from '../../shared/ui/Scene3D';
import styles from './Luxury.module.css';
import { LuxuryStaticArt } from './LuxuryStaticArt';

const LuxuryScene = lazy(() => import('./LuxuryScene'));

const reveal = (delay: number) => ({
  initial: { opacity: 0, y: 30 },
  animate: { opacity: 1, y: 0 },
  transition: { duration: 1, delay, ease: [0.16, 1, 0.3, 1] as const },
});

export function LuxuryHero() {
  const { t } = useI18n();
  const labels = useMemo(
    () => ({ seatTemplate: (row: string, seat: number) => t('seats.seat', { row, number: seat }), demo: t('demo.badge') }),
    [t],
  );
  return (
    <section className={styles.hero} aria-labelledby="lux-hero-title">
      <div className={styles.heroText}>
        <motion.p className={styles.kicker} {...reveal(0)}>
          {t('luxury.hero.kicker')} — {t('demo.badge')}
        </motion.p>
        <motion.h1 id="lux-hero-title" className={styles.heroTitle} {...reveal(0.1)}>
          {t('luxury.hero.title')}
        </motion.h1>
        <motion.p className={styles.lead} {...reveal(0.2)}>
          {t('luxury.hero.text')}
        </motion.p>
        <motion.a href="#events" className={styles.button} {...reveal(0.3)}>
          {t('luxury.hero.cta')}
          <span aria-hidden="true">→</span>
        </motion.a>
      </div>
      <div className={styles.heroScene}>
        <Scene3D scene={LuxuryScene} sceneProps={{ labels }} fallback={<LuxuryStaticArt />} />
      </div>
    </section>
  );
}
