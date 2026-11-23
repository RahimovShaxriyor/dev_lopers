import { lazy } from 'react';
import { motion, useScroll, useTransform } from 'motion/react';
import { useI18n } from '../../shared/i18n/context';
import { Scene3D } from '../../shared/ui/Scene3D';
import styles from './Neo.module.css';
import { NeoStaticArt } from './NeoStaticArt';

const NeoScene = lazy(() => import('./NeoScene'));

export function NeoHero() {
  const { t } = useI18n();
  const { scrollY } = useScroll();
  // the scene moves slower than the page and fades out: a sense of depth while scrolling
  const sceneY = useTransform(scrollY, [0, 600], [0, 120]);
  const sceneOpacity = useTransform(scrollY, [0, 500], [1, 0.25]);

  return (
    <section className={styles.hero} aria-labelledby="neo-hero-title">
      <motion.div className={styles.heroScene} style={{ y: sceneY, opacity: sceneOpacity }}>
        <Scene3D scene={NeoScene} fallback={<NeoStaticArt />} />
      </motion.div>
      <div className={styles.heroContent}>
        <motion.p
          className={styles.kicker}
          initial={{ opacity: 0, y: 16 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.6, ease: [0.22, 1, 0.36, 1] }}
        >
          {t('neo.hero.kicker')}
        </motion.p>
        <motion.h1
          id="neo-hero-title"
          className={styles.heroTitle}
          initial={{ opacity: 0, y: 24 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.8, delay: 0.08, ease: [0.22, 1, 0.36, 1] }}
        >
          {t('neo.hero.title')}
        </motion.h1>
        <motion.p
          className={styles.heroText}
          initial={{ opacity: 0, y: 24 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.8, delay: 0.16, ease: [0.22, 1, 0.36, 1] }}
        >
          {t('neo.hero.text')}
        </motion.p>
        <motion.a
          href="#events"
          className={styles.buttonPrimary}
          initial={{ opacity: 0, y: 24 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.8, delay: 0.24, ease: [0.22, 1, 0.36, 1] }}
        >
          {t('neo.hero.cta')}
        </motion.a>
      </div>
    </section>
  );
}
