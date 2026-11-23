import { useEffect } from 'react';
import { useLocation } from 'react-router';

/** Scrolls to #anchor after navigation (for links like "/concept/x#events" from another page). */
export function useHashScroll() {
  const { hash, pathname } = useLocation();
  useEffect(() => {
    if (!hash) {
      return;
    }
    // wait one frame: the page may still be rendering after a route change
    const frame = requestAnimationFrame(() => document.getElementById(hash.slice(1))?.scrollIntoView());
    return () => cancelAnimationFrame(frame);
  }, [hash, pathname]);
}
