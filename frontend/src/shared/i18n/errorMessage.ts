import { ApiError } from '../../api/ApiError';
import type { I18n } from './context';
import type { MessageKey } from './messages.ru';
import { ru } from './messages.ru';

/** Translated text for any error: API codes we know, otherwise a general message. Never the raw detail. */
export function errorMessage(error: unknown, t: I18n['t'], params?: Record<string, string | number>): string {
  if (error instanceof ApiError) {
    const key = `error.${error.code}` as MessageKey;
    if (key in ru) {
      return t(key, params);
    }
    if (error.status === 0) {
      return t('error.NETWORK_ERROR');
    }
    if (error.status === 401) {
      return t('error.UNAUTHORIZED');
    }
    if (error.status === 403) {
      return t('error.FORBIDDEN');
    }
    if (error.status >= 500) {
      return t('error.SERVICE_UNAVAILABLE');
    }
  }
  return t('error.UNEXPECTED_ERROR');
}
