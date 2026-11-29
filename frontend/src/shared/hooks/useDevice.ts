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

/** Phones and small tablets (or touch-only devices): 3D scenes use their light quality tier. */
export function useIsCompact(): boolean {
  return useMediaQuery('(max-width: 767px), (pointer: coarse) and (max-width: 1024px)');
}

let webglSupport: boolean | undefined;

/** Checks once whether a WebGL 2 context can be created. Add ?noWebGL to the address to test the fallback. */
export function hasWebGL(): boolean {
  if (webglSupport === undefined) {
    if (new URLSearchParams(window.location.search).has('noWebGL')) {
      webglSupport = false;
    } else {
      try {
        const canvas = document.createElement('canvas');
        // three.js renders with WebGL 2 only: a WebGL 1 device gets the static version without the download
        const context = canvas.getContext('webgl2');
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

interface NetworkInformationLike {
  saveData?: boolean;
}

/**
 * The visitor asked to save data (Chrome "Lite mode", Android data saver) or prefers reduced data: big
 * downloads such as three.js are skipped. Checked once, like WebGL support.
 */
let saveData: boolean | undefined;

export function prefersSaveData(): boolean {
  if (saveData === undefined) {
    const connection = (navigator as Navigator & { connection?: NetworkInformationLike }).connection;
    saveData = connection?.saveData === true || window.matchMedia('(prefers-reduced-data: reduce)').matches;
  }
  return saveData;
}

/** CPU cores and memory as far as the browser tells them (both may be undefined). */
export function hardwareHints(): { cores?: number; memory?: number } {
  const memory = (navigator as Navigator & { deviceMemory?: number }).deviceMemory;
  return { cores: navigator.hardwareConcurrency || undefined, memory };
}
