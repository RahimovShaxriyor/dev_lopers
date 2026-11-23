/**
 * Only allows addresses of this site as the return address after login (no open redirect).
 * Parsed as a URL, so tricks like "//evil.example", "/\\evil.example" or "/\t/evil.example" are rejected.
 */
export function safeNext(value: string | null, origin: string = window.location.origin): string {
  if (!value || !value.startsWith('/')) {
    return '/';
  }
  try {
    const url = new URL(value, origin);
    return url.origin === origin ? url.pathname + url.search + url.hash : '/';
  } catch {
    return '/';
  }
}
