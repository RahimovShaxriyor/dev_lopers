import { createContext, useContext, type RefObject } from 'react';
import { beatAt, SHOW_START_SECONDS, STILL_SECONDS, type BeatState } from './beat';

export interface Show {
  /** Show time in seconds; it advances only while the scene animates. */
  seconds: number;
  /** Beat values for `seconds`, filled once per frame by ShowClock before anything else reads them. */
  beat: BeatState;
}

/**
 * Where the moving show is: a new canvas (lower quality tier, the visitor came back to the home page) continues
 * from this moment instead of starting over.
 */
export const showResume = { seconds: SHOW_START_SECONDS };

export function createShow(still: boolean): Show {
  const seconds = still ? STILL_SECONDS : showResume.seconds;
  return { seconds, beat: beatAt(seconds) };
}

export const ShowContext = createContext<RefObject<Show> | null>(null);

/** The shared show clock. Read `.current` only inside useFrame, never while rendering. */
export function useShow(): RefObject<Show> {
  const show = useContext(ShowContext);
  if (!show) {
    throw new Error('useShow() needs a <ShowClock> above it');
  }
  return show;
}
