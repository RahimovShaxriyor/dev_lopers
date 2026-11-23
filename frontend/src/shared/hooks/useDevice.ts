import { useSyncExternalStore } from 'react';

function subscribeTo(query: string) {
  return (onChange: () => void) => {
    const media = window.matchMedia(query);
    media.addEventListener('change', onChange);
    return () => media.removeEventListener('change', onChange);
  };
}

/** Live value of a CSS media query. */
export function useMediaQuery(query: string): boolean {
  return useSyncExternalStore(subscribeTo(query), () => window.matchMedia(query).matches, () => false);
}

export function usePrefersReducedMotion(): boolean {
  return useMediaQuery('(prefers-reduced-motion: reduce)');
}

/** Phones and small tablets (or touch-only devices): heavy 3D scenes are replaced by static art. */
export function useIsCompact(): boolean {
  return useMediaQuery('(max-width: 767px), (pointer: coarse) and (max-width: 1024px)');
}

let webglSupport: boolean | undefined;

/** Checks once whether a WebGL context can be created. Add ?noWebGL to the address to test the fallback. */
export function hasWebGL(): boolean {
  if (webglSupport === undefined) {
    if (new URLSearchParams(window.location.search).has('noWebGL')) {
      webglSupport = false;
    } else {
      try {
        const canvas = document.createElement('canvas');
        webglSupport = Boolean(canvas.getContext('webgl2') ?? canvas.getContext('webgl'));
      } catch {
        webglSupport = false;
      }
    }
  }
  return webglSupport;
}
