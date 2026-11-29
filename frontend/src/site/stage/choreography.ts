import type { BeatState } from './beat';

export interface Fixture {
  pan: number;
  tilt: number;
  intensity: number;
}

/** Where a fixture points: patterns change with the section of the show and every phrase. */
export function aimFixture(index: number, count: number, beat: BeatState, out: Fixture): Fixture {
  const spread = count > 1 ? index / (count - 1) - 0.5 : 0; // -0.5 .. 0.5 across the truss
  const tau = Math.PI * 2;
  const odd = index % 2 === 1 ? 1 : -1;
  if (beat.section === 'drop') {
    if (beat.phrase % 2 === 0) {
      // crossing pairs, one swing per bar
      out.pan = odd * 0.55 * Math.sin((tau * beat.beats) / 4);
      out.tilt = 0.7 + 0.22 * Math.sin((tau * beat.beats) / 2 + spread * Math.PI);
    } else {
      // a wave running along the truss
      out.pan = spread * 0.9 + 0.3 * Math.sin((tau * beat.beats) / 4 - spread * 5);
      out.tilt = 0.75 + 0.25 * Math.sin((tau * beat.beats) / 2 - spread * 6);
    }
    // the beams that hit the beat change along the truss: a chase
    const chase = Math.floor(beat.beats) % count === index ? 1 : 0;
    out.intensity = 0.6 + 0.2 * beat.kick + chase * 0.3 * beat.kick;
  } else if (beat.section === 'build') {
    // the fan opens and the beams rise towards the crowd as the build-up grows
    out.pan = spread * (0.5 + 0.7 * Math.abs(Math.sin((Math.PI * beat.beats) / 2)));
    out.tilt = 0.35 + 0.45 * beat.build;
    out.intensity = 0.45 + 0.4 * beat.build + 0.2 * beat.kick;
  } else {
    // slow searching sweep
    out.pan = spread * 0.6 + 0.35 * Math.sin((tau * beat.beats) / 8 + spread * 2.5);
    out.tilt = 0.4 + 0.15 * Math.sin((tau * beat.beats) / 16 + index);
    out.intensity = 0.5 + 0.12 * beat.kick;
  }
  return out;
}
