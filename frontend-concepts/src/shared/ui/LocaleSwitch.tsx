import { useI18n } from '../i18n/context';
import { LOCALES } from '../types';

/** uz / ru / en buttons. Styling comes from the concept through class names. */
export function LocaleSwitch({ className, buttonClassName }: { className?: string; buttonClassName?: string }) {
  const { locale, setLocale, t } = useI18n();
  return (
    <div className={className} role="group" aria-label={t('locale.label')}>
      {LOCALES.map((option) => (
        <button
          key={option}
          type="button"
          className={buttonClassName}
          aria-pressed={option === locale}
          onClick={() => setLocale(option)}
        >
          {option.toUpperCase()}
        </button>
      ))}
    </div>
  );
}
