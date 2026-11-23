import { useEffect, useRef } from 'react';

/** Keeps the browser tab title in the current language. */
export function useDocumentTitle(title: string) {
  useEffect(() => {
    document.title = title;
  }, [title]);
}

/**
 * Moves keyboard / screen reader focus to an element when it appears (for example the heading of a
 * success screen that replaces the form the focus was in). The element needs tabIndex={-1}.
 */
export function useFocusOnMount<T extends HTMLElement>() {
  const ref = useRef<T>(null);
  useEffect(() => {
    ref.current?.focus();
  }, []);
  return ref;
}
