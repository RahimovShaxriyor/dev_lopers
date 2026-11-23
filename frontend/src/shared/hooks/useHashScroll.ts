import { useEffect } from 'react';
import { useLocation } from 'react-router';

/** How long to wait for the target: page transitions finish their exit animation first (up to ~0.5 s). */
const MAX_WAIT_MS = 2000;

/** Scrolls to #anchor after navigation (for links like "/concept/x#events" from another page). */
export function useHashScroll() {
  const { hash, pathname } = useLocation();
  useEffect(() => {
    if (!hash) {
      return;
    }
    const started = performance.now();
    let frame = 0;
    // the new page may mount only after the old one has animated out, so keep looking for a moment
    const tryScroll = () => {
      const target = document.getElementById(hash.slice(1));
      if (target) {
        target.scrollIntoView();
      } else if (performance.now() - started < MAX_WAIT_MS) {
        frame = requestAnimationFrame(tryScroll);
      }
    };
    frame = requestAnimationFrame(tryScroll);
    return () => cancelAnimationFrame(frame);
  }, [hash, pathname]);
}
