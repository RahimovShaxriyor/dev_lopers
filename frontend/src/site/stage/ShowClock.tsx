import { useFrame } from '@react-three/fiber';
import { useRef, type ReactNode } from 'react';
import { beatAt } from './beat';
import { createShow, ShowContext, showResume, type Show } from './showContext';

/** A long frame (hidden tab, busy page) must not make the show jump forward. */
const MAX_STEP = 0.1;

/**
 * One timeline for the whole stage. It runs first in every frame (priority -1), so lights, LED wall, DJ and
 * crowd all read the same beat. Pausing stops the time; resuming continues without a jump.
 */
export function ShowClock({ animate, still, children }: { animate: boolean; still: boolean; children: ReactNode }) {
  const show = useRef<Show>(createShow(still));
  useFrame((_, delta) => {
    if (animate) {
      show.current.seconds += Math.min(delta, MAX_STEP);
      beatAt(show.current.seconds, show.current.beat);
      showResume.seconds = show.current.seconds;
    }
  }, -1);
  return <ShowContext.Provider value={show}>{children}</ShowContext.Provider>;
}
