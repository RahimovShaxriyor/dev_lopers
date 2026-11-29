import { describe, expect, it } from 'vitest';
import { BARS_PER_PHRASE, beatAt, BEATS_PER_BAR, BPM, createBeatState, DROP_SECONDS_AFTER_START, flashAt, SHOW_START_SECONDS, STILL_SECONDS } from './beat';
import { aimFixture } from './choreography';

const BEAT = 60 / BPM;
const BAR = BEAT * BEATS_PER_BAR;
const PHRASE = BAR * BARS_PER_PHRASE;

describe('beatAt', () => {
  it('counts beats, bars and phrases at 124 BPM', () => {
    const state = beatAt(BEAT * 4.5);
    expect(state.beats).toBeCloseTo(4.5);
    expect(state.beatPhase).toBeCloseTo(0.5);
    expect(state.bar).toBe(1);
    expect(state.barPhase).toBeCloseTo(0.125);
    expect(beatAt(PHRASE + BAR * 2).bar).toBe(2);
    expect(beatAt(PHRASE + BAR * 2).phrase).toBe(1);
  });

  it('plays groove, build-up and drop in every phrase', () => {
    expect(beatAt(BAR * 2).section).toBe('groove');
    expect(beatAt(BAR * 6.5).section).toBe('build');
    expect(beatAt(BAR * 6.5).build).toBeCloseTo(0.25);
    expect(beatAt(BAR * 9).section).toBe('drop');
    expect(beatAt(BAR * 9).sinceDrop).toBeCloseTo(BAR);
    expect(beatAt(BAR * 2).sinceDrop).toBe(Infinity);
    expect(beatAt(PHRASE + BAR * 9).section).toBe('drop');
  });

  it('kicks on the beat and decays before the next one', () => {
    expect(beatAt(BEAT * 3).kick).toBeCloseTo(1);
    expect(beatAt(BEAT * 3.5).kick).toBeLessThan(0.05);
  });

  it('fills the given state object (no allocation per frame)', () => {
    const state = createBeatState();
    expect(beatAt(12.3, state)).toBe(state);
  });

  it('starts in the build-up and stills in the drop', () => {
    expect(beatAt(SHOW_START_SECONDS).section).toBe('build');
    expect(beatAt(SHOW_START_SECONDS + DROP_SECONDS_AFTER_START + 0.01).section).toBe('drop');
    expect(DROP_SECONDS_AFTER_START).toBeCloseTo(BAR);
    expect(beatAt(STILL_SECONDS).section).toBe('drop');
    expect(beatAt(-1).beats).toBe(0);
  });
});

describe('flashAt (WCAG 2.3.1)', () => {
  it('never flashes more than three times in any second', () => {
    const step = 0.005; // seconds
    const starts: number[] = [];
    let previous = 0;
    for (let t = 0; t < PHRASE * 2; t += step) {
      const flash = flashAt((t * BPM) / 60);
      if (flash > 0 && previous === 0) {
        starts.push(t);
      }
      previous = flash;
    }
    expect(starts.length).toBeGreaterThan(0);
    for (const start of starts) {
      expect(starts.filter((t) => t >= start && t < start + 1).length).toBeLessThanOrEqual(3);
    }
  });

  it('flashes only in the drop', () => {
    for (let beat = 0; beat < 8 * BEATS_PER_BAR; beat++) {
      expect(flashAt(beat + 0.01)).toBe(0);
    }
    expect(flashAt(8 * BEATS_PER_BAR + 0.01)).toBeGreaterThan(0.9);
  });
});

describe('aimFixture', () => {
  it('keeps every moving head inside its mechanical range in all sections', () => {
    const fixture = { pan: 0, tilt: 0, intensity: 0 };
    for (let t = 0; t < PHRASE * 2; t += 0.1) {
      const beat = beatAt(t);
      for (let index = 0; index < 8; index++) {
        aimFixture(index, 8, beat, fixture);
        expect(Math.abs(fixture.pan)).toBeLessThan(1.2);
        expect(fixture.tilt).toBeGreaterThan(0.2);
        expect(fixture.tilt).toBeLessThan(1.1);
        expect(fixture.intensity).toBeGreaterThan(0);
      }
    }
  });
});
