/**
 * The show clock of the hero stage: a fixed tempo instead of audio (there is no sound on the page).
 * Every light, the LED wall, the DJ and the crowd read the same values, so the whole room moves together.
 */
export const BPM = 124;
export const BEATS_PER_BAR = 4;
/** One phrase of the show: groove → build-up → drop, then it repeats (16 bars ≈ 31 s at 124 BPM). */
export const BARS_PER_PHRASE = 16;
/** Bars 0-5 groove, 6-7 build-up, 8-15 drop (lasers, confetti, hands up). */
const BUILD_BAR = 6;
const DROP_BAR = 8;
const BAR_SECONDS = (BEATS_PER_BAR * 60) / BPM;
/** The visitor arrives in the last bar of the build-up, so the first drop comes after about 2 seconds. */
export const SHOW_START_SECONDS = (DROP_BAR - 1) * BAR_SECONDS;
/** The first drop comes this many seconds after the show starts (the frame-rate check measures it). */
export const DROP_SECONDS_AFTER_START = DROP_BAR * BAR_SECONDS - SHOW_START_SECONDS;
/** Reduced motion shows one frame: the middle of the drop, when the stage is fully lit. */
export const STILL_SECONDS = ((DROP_BAR + 1.5) * BEATS_PER_BAR * 60) / BPM;

export type Section = 'groove' | 'build' | 'drop';

export interface BeatState {
  /** Beats since the show started (fractional). */
  beats: number;
  /** 0..1 inside the current beat. */
  beatPhase: number;
  /** Index of the bar inside the phrase (0..15). */
  bar: number;
  /** 0..1 inside the current bar. */
  barPhase: number;
  /** Phrases since the show started: changes the light pattern every phrase. */
  phrase: number;
  section: Section;
  /** Kick drum: 1 right on the beat, decays quickly to 0. */
  kick: number;
  /** 0..1 how far the build-up has gone (0 outside the build-up), used for rising energy. */
  build: number;
  /** Strength of the white flash (0..1), see flashAt(). */
  flash: number;
  /** Seconds since the drop started (Infinity outside the drop): confetti and sparks start with the drop. */
  sinceDrop: number;
}

export function createBeatState(): BeatState {
  return { beats: 0, beatPhase: 0, bar: 0, barPhase: 0, phrase: 0, section: 'groove', kick: 0, build: 0, flash: 0, sinceDrop: Infinity };
}

const positiveModulo = (value: number, modulo: number) => ((value % modulo) + modulo) % modulo;

/**
 * Fills `state` for a moment of the show (no allocation: it runs every frame).
 * `seconds` is the show time, not the page time: pausing the show stops it.
 */
export function beatAt(seconds: number, state: BeatState = createBeatState()): BeatState {
  const beats = (Math.max(seconds, 0) * BPM) / 60;
  const beatPhase = beats - Math.floor(beats);
  const bars = beats / BEATS_PER_BAR;
  const barInShow = Math.floor(bars);
  const bar = positiveModulo(barInShow, BARS_PER_PHRASE);
  state.beats = beats;
  state.beatPhase = beatPhase;
  state.bar = bar;
  state.barPhase = bars - barInShow;
  state.phrase = Math.floor(bars / BARS_PER_PHRASE);
  state.section = bar >= DROP_BAR ? 'drop' : bar >= BUILD_BAR ? 'build' : 'groove';
  state.kick = Math.exp(-beatPhase * 7);
  state.build = state.section === 'build' ? (bar - BUILD_BAR + state.barPhase) / (DROP_BAR - BUILD_BAR) : 0;
  state.flash = flashAt(beats);
  state.sinceDrop = state.section === 'drop' ? ((bar - DROP_BAR + state.barPhase) * BEATS_PER_BAR * 60) / BPM : Infinity;
  return state;
}

/** One flash lasts this part of a beat (≈ 0.1 s at 124 BPM). */
const FLASH_LENGTH = 0.2;

/**
 * White flashes, kept safe for photosensitive visitors (WCAG 2.3.1: no more than three flashes in any second):
 * at most one flash per beat (124 BPM ≈ 2.07 per second), only on the four beats that start the drop and on
 * the last beat of every second drop bar. A flash whitens the LED wall and boosts the stage washes; keep the rate
 * at most one per beat if this changes, because the wall is a large part of the picture.
 */
export function flashAt(beats: number): number {
  const beat = Math.floor(beats);
  const phase = beats - beat;
  if (phase >= FLASH_LENGTH) {
    return 0;
  }
  const bar = positiveModulo(Math.floor(beat / BEATS_PER_BAR), BARS_PER_PHRASE);
  const beatInBar = positiveModulo(beat, BEATS_PER_BAR);
  const dropStart = bar === DROP_BAR;
  const dropAccent = bar > DROP_BAR && beatInBar === BEATS_PER_BAR - 1 && bar % 2 === 1;
  if (!dropStart && !dropAccent) {
    return 0;
  }
  return 1 - phase / FLASH_LENGTH;
}
