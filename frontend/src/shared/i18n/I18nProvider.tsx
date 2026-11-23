import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { readStorage, writeStorage } from '../storage';
import { LOCALES, type Locale } from '../types';
import { I18nContext, type I18n } from './context';
import { en } from './messages.en';
import { ru, type MessageKey } from './messages.ru';
import { uz } from './messages.uz';
import { interpolate } from './interpolate';

const DICTIONARIES: Record<Locale, Record<MessageKey, string>> = { uz, ru, en };
const STORAGE_KEY = 'chipta.locale';

function initialLocale(): Locale {
  const saved = readStorage(() => localStorage, STORAGE_KEY);
  return LOCALES.find((locale) => locale === saved) ?? 'ru';
}

export function I18nProvider({ children }: { children: ReactNode }) {
  const [locale, setLocaleState] = useState<Locale>(initialLocale);

  useEffect(() => {
    document.documentElement.lang = locale;
  }, [locale]);

  const setLocale = useCallback((next: Locale) => {
    writeStorage(() => localStorage, STORAGE_KEY, next);
    setLocaleState(next);
  }, []);

  const value = useMemo<I18n>(
    () => ({
      locale,
      setLocale,
      t: (key, params) => interpolate(DICTIONARIES[locale][key], params),
    }),
    [locale, setLocale],
  );

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}
