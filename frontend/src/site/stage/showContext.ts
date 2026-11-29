import { createContext, useContext, type RefObject } from 'react';
import { beatAt, SHOW_START_SECONDS, STILL_SECONDS, type BeatState } from './beat';

export interface Show {
  /** Show time in seconds; it advances only while the scene animates. */
  seconds: number;
  /** Beat values for `seconds`, filled once per frame by ShowClock before anything else reads them. */
  beat: BeatState;
}

export function createShow(still: boolean): Show {
  const seconds = still ? STILL_SECONDS : SHOW_START_SECONDS;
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
