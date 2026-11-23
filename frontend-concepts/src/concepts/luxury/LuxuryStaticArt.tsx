import { hasWebGL } from '../../shared/hooks/useDevice';
import { useI18n } from '../../shared/i18n/context';
import styles from './Luxury.module.css';

/** Without WebGL: three paper tickets fanned out, drawn with CSS. */
export function LuxuryStaticArt() {
  const { t } = useI18n();
  return (
    <div className={styles.staticArt}>
      {[-14, -3, 9].map((angle, index) => (
        <div key={angle} className={styles.staticTicket} style={{ transform: `rotate(${angle}deg) translateY(${index * -6}px)` }} aria-hidden="true">
          <span className={styles.staticTicketBand} />
          <span className={styles.staticTicketTitle}>Chipta</span>
          <span className={styles.staticTicketLine}>{t('seats.seat', { row: 'C', number: 7 + index })}</span>
        </div>
      ))}
      {!hasWebGL() && <p className={styles.staticCaption}>{t('webgl.fallback')}</p>}
    </div>
  );
}
