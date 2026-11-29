import { useSyncExternalStore } from 'react';

type Subscribe = (onChange: () => void) => () => void;

/** One subscribe function per query: a new function on every render would make React resubscribe each time. */
const subscribers = new Map<string, Subscribe>();

function subscribeTo(query: string): Subscribe {
  let subscribe = subscribers.get(query);
  if (!subscribe) {
    subscribe = (onChange) => {
      const media = window.matchMedia(query);
      media.addEventListener('change', onChange);
      return () => media.removeEventListener('change', onChange);
    };
    subscribers.set(query, subscribe);
  }
  return subscribe;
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
        const context = canvas.getContext('webgl2') ?? canvas.getContext('webgl');
        webglSupport = context !== null;
        // the browser allows only a few live WebGL contexts: free the test one right away
        context?.getExtension('WEBGL_lose_context')?.loseContext();
      } catch {
        webglSupport = false;
      }
    }
  }
  return webglSupport;
}
