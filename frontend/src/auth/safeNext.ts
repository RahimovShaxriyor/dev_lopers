/** Only allows paths of this site as a return address (no open redirect to other domains). */
export function safeNext(value: string | null): string {
  return value && value.startsWith('/') && !value.startsWith('//') ? value : '/';
}
