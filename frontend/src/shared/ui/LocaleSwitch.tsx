import { useI18n } from '../i18n/context';
import { LOCALES } from '../types';

interface LocaleSwitchProps {
  className?: string;
  buttonsClassName?: string;
  buttonClassName?: string;
  selectClassName?: string;
}

/** Full language buttons on wide screens and one compact native selector on phones. */
export function LocaleSwitch({ className, buttonsClassName, buttonClassName, selectClassName }: LocaleSwitchProps) {
  const { locale, setLocale, t } = useI18n();
  return (
    <div className={className}>
      <div className={buttonsClassName} role="group" aria-label={t('locale.label')}>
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
      <label className={selectClassName}>
        <span className="visually-hidden">{t('locale.label')}</span>
        <select value={locale} onChange={(event) => setLocale(event.target.value as typeof locale)}>
          {LOCALES.map((option) => (
            <option key={option} value={option}>
              {option.toUpperCase()}
            </option>
          ))}
        </select>
      </label>
    </div>
  );
}
