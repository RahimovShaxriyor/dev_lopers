import { hasWebGL } from '../../shared/hooks/useDevice';
import { useI18n } from '../../shared/i18n/context';
import styles from './Neo.module.css';

/** The hero without WebGL (phones, old devices): a glowing ticket drawn with CSS and SVG. */
export function NeoStaticArt() {
  const { t } = useI18n();
  return (
    <div className={styles.staticArt}>
      <div className={styles.staticGlow} aria-hidden="true" />
      <svg className={styles.staticTicket} viewBox="0 0 320 180" aria-hidden="true">
        <defs>
          <linearGradient id="neo-ticket" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stopColor="#7c3aed" />
            <stop offset="1" stopColor="#22d3ee" />
          </linearGradient>
        </defs>
        <path
          d="M16 8h288a8 8 0 0 1 8 8v52a22 22 0 0 0 0 44v52a8 8 0 0 1-8 8H16a8 8 0 0 1-8-8v-52a22 22 0 0 0 0-44V16a8 8 0 0 1 8-8z"
          fill="rgb(17 14 34 / 0.85)"
          stroke="url(#neo-ticket)"
          strokeWidth="2"
        />
        <line x1="220" y1="24" x2="220" y2="156" stroke="#22d3ee" strokeOpacity="0.5" strokeDasharray="4 6" />
        <text x="36" y="76" fill="#e9e5ff" fontSize="26" fontWeight="700" fontFamily="'Exo 2 Variable', sans-serif">
          CHIPTA
        </text>
        <text x="36" y="104" fill="#a5b4fc" fontSize="12" letterSpacing="4" fontFamily="'Exo 2 Variable', sans-serif">
          {t('neo.hero.kicker').toUpperCase()}
        </text>
        <rect x="244" y="64" width="44" height="44" rx="6" fill="none" stroke="#a78bfa" strokeWidth="2" />
      </svg>
      {!hasWebGL() && <p className={styles.staticCaption}>{t('webgl.fallback')}</p>}
    </div>
  );
}
