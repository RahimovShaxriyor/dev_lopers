import { describe, expect, it } from 'vitest';
import { addFrame, chooseTier, createFrameMeter, MEASURE_SECONDS, TIER_SETTINGS, tierAfterMeasure } from './sceneQuality';

const WARMUP = 2.2;

const desktop = { webgl: true, compact: false, saveData: false, cores: 8, memory: 8 };

describe('chooseTier', () => {
  it('gives desktops the full scene and phones the light one', () => {
    expect(chooseTier(desktop)).toBe('high');
    expect(chooseTier({ ...desktop, compact: true })).toBe('low');
  });

  it('uses the light tier on weak computers and the high one when the browser hides the hardware', () => {
    expect(chooseTier({ ...desktop, cores: 2 })).toBe('low');
    expect(chooseTier({ ...desktop, memory: 2 })).toBe('low');
    expect(chooseTier({ webgl: true, compact: false, saveData: false })).toBe('high');
  });

  it('shows the static poster without WebGL or with data saver, even on a desktop', () => {
    expect(chooseTier({ ...desktop, webgl: false })).toBe('poster');
    expect(chooseTier({ ...desktop, saveData: true })).toBe('poster');
    expect(chooseTier({ ...desktop, compact: true, saveData: true })).toBe('poster');
  });
});

describe('tierAfterMeasure', () => {
  it('keeps a tier that runs smoothly', () => {
    expect(tierAfterMeasure('high', 59)).toBe('high');
    expect(tierAfterMeasure('low', 30)).toBe('low');
  });

  it('lowers a slow tier one step', () => {
    expect(tierAfterMeasure('high', 40)).toBe('low');
    expect(tierAfterMeasure('low', 20)).toBe('poster');
    // battery saver caps animation at 30 Hz: the light tier stays
    expect(tierAfterMeasure('low', 30)).toBe('low');
    expect(tierAfterMeasure('poster', 5)).toBe('poster');
  });
});

describe('frame meter', () => {
  const feed = (fps: number, seconds: number) => {
    const meter = createFrameMeter(WARMUP);
    let result: number | undefined;
    let elapsed = 0;
    while (result === undefined && elapsed < seconds) {
      result = addFrame(meter, 1 / fps);
      elapsed += 1 / fps;
    }
    return { result, elapsed, meter };
  };

  it('reports the frame rate after the warm-up and 2 s of frames, once', () => {
    const { result, elapsed, meter } = feed(30, 10);
    expect(result).toBeCloseTo(30, 0);
    expect(elapsed).toBeGreaterThanOrEqual(WARMUP + MEASURE_SECONDS - 0.05);
    expect(elapsed).toBeLessThan(WARMUP + MEASURE_SECONDS + 0.1);
    expect(addFrame(meter, 1 / 30)).toBeUndefined();
  });

  it('ignores long frames (hidden tab) and skips the warm-up frames', () => {
    const meter = createFrameMeter(WARMUP);
    expect(addFrame(meter, 5)).toBeUndefined();
    expect(addFrame(meter, 0)).toBeUndefined();
    expect(meter.elapsed).toBe(0);
    // slow shader compilation in the warm-up does not count
    addFrame(meter, 0.2);
    addFrame(meter, 0.2);
    let result: number | undefined;
    for (let i = 0; i < 400 && result === undefined; i++) {
      result = addFrame(meter, 1 / 60);
    }
    expect(result).toBeGreaterThan(55);
  });

  it('uses the median frame, so a few page stalls do not lower a fast device', () => {
    const meter = createFrameMeter(0);
    let result: number | undefined;
    for (let i = 0; i < 400 && result === undefined; i++) {
      result = addFrame(meter, i % 20 === 0 ? 0.2 : 1 / 60);
    }
    expect(result).toBeCloseTo(60, 0);
  });
});

describe('tier settings', () => {
  it('keeps the phone tier light', () => {
    const { low, high } = TIER_SETTINGS;
    expect(low.dpr[1]).toBeLessThanOrEqual(1.25);
    expect(low.antialias).toBe(false);
    expect(low.realLights).toBeLessThanOrEqual(2);
    expect(low.movingHeads).toBeLessThan(high.movingHeads);
    expect(low.crowd).toBeLessThan(high.crowd);
    expect(high.dpr[1]).toBeLessThanOrEqual(2);
  });
});
