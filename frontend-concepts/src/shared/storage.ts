/**
 * localStorage / sessionStorage can throw (blocked by browser settings, private mode, full).
 * The app must keep working without them, so every access goes through these helpers.
 */
export function readStorage(storage: () => Storage, key: string): string | null {
  try {
    return storage().getItem(key);
  } catch {
    return null;
  }
}

export function writeStorage(storage: () => Storage, key: string, value: string | null): void {
  try {
    if (value === null) {
      storage().removeItem(key);
    } else {
      storage().setItem(key, value);
    }
  } catch {
    // not saved: the value still lives in React state for this visit
  }
}
