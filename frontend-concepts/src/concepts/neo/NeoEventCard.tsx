import { motion } from 'motion/react';
import { Link } from 'react-router';
import { dateParts, formatMoney, formatTime } from '../../shared/domain/format';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent } from '../../shared/types';
import { Poster } from '../../shared/ui/Poster';
import styles from './Neo.module.css';
import { neoPaths } from './paths';

export function NeoEventCard({ event, index }: { event: DemoEvent; index: number }) {
  const { t, locale } = useI18n();
  const { day, month } = dateParts(event.startsAt, locale);
  return (
    <motion.li
      className={styles.card}
      initial={{ opacity: 0, y: 28 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, margin: '-60px' }}
      transition={{ duration: 0.6, delay: (index % 4) * 0.06, ease: [0.22, 1, 0.36, 1] }}
    >
      <div className={styles.cardMedia}>
        <Poster event={event} variant="neon" className={styles.cardPoster} />
        <span className={styles.dateChip}>
          <strong>{day}</strong>
          {month}
        </span>
      </div>
      <div className={styles.cardBody}>
        <span className={styles.cardCategory}>{t(`category.${event.category}`)}</span>
        <h3 className={styles.cardTitle}>
          {/* the link covers the whole card (see .cardLink::after) */}
          <Link to={neoPaths.event(event.id)} className={styles.cardLink}>
            {event.title}
          </Link>
        </h3>
        <p className={styles.cardMeta}>
          {event.city[locale]} · {event.venue} · {formatTime(event.startsAt, locale)}
        </p>
        <p className={styles.cardPrice}>{t('event.from', { price: formatMoney(event.minPriceMinor, locale) })}</p>
      </div>
    </motion.li>
  );
}
