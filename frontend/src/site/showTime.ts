import { createContext, useContext } from 'react';

export const ShowTime = createContext({ current: 0 });
export function useShowTime() { return useContext(ShowTime); }

/** Shared audience rhythm: one side-to-side cycle per four beats at 108 BPM. */
export function audienceMotion(time: number) {
  const beat = time * Math.PI * 3.6;
  return { sway: Math.sin(beat / 4), bounce: Math.max(0, Math.sin(beat)) };
}
