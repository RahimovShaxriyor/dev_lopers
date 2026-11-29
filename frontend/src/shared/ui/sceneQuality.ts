/**
 * Quality tiers of the 3D hero. Pure functions: the tier is chosen from what the browser tells about the
 * device and lowered quickly when the frame rate shows the device cannot keep up.
 *
 * - high: desktop GPU, every effect, antialiasing, pixel ratio up to 1.5;
 * - low: phones, tablets and weak computers: the same picture with fewer beams, crowd and haze layers,
 *   one laser fan instead of three, one real light, no antialiasing, pixel ratio up to 1.25;
 * - poster: no 3D at all (no WebGL, data saver, or the low tier was still too slow): static artwork.
 * Reduced motion is not a tier: the scene of the chosen tier is drawn once as a still frame.
 */
export type SceneTier = 'high' | 'low' | 'poster';

export interface DeviceInfo {
  webgl: boolean;
  /** Phone or small touch tablet (useIsCompact). */
  compact: boolean;
  /** navigator.connection.saveData or prefers-reduced-data. */
  saveData: boolean;
  /** navigator.hardwareConcurrency (undefined when the browser hides it). */
  cores?: number;
  /** navigator.deviceMemory in GB (Chromium only). */
  memory?: number;
}

export function chooseTier(device: DeviceInfo): SceneTier {
  if (!device.webgl || device.saveData) {
    return 'poster';
  }
  const weakComputer = (device.cores !== undefined && device.cores <= 2) || (device.memory !== undefined && device.memory <= 2);
  return device.compact || weakComputer ? 'low' : 'high';
}

/**
 * Below this frame rate the tier is lowered: high → low, low → poster. The low limit stays under 30, so a phone
 * in battery saver (the browser caps animation at 30 Hz) keeps its 3D.
 */
export const MIN_FPS: Record<Exclude<SceneTier, 'poster'>, number> = { high: 45, low: 24 };

export function tierAfterMeasure(tier: SceneTier, fps: number): SceneTier {
  if (tier === 'poster' || fps >= MIN_FPS[tier]) {
    return tier;
  }
  return tier === 'high' ? 'low' : 'poster';
}

/** How long the frame rate is measured (seconds of animated frames). */
export const MEASURE_SECONDS = 2;
/** A longer frame means the tab was hidden or the page was busy elsewhere: it is not counted. */
const MAX_COUNTED_FRAME = 0.25;

export interface FrameMeter {
  /** Animated seconds to skip first: shader compilation, page loading, and the scene should be at its heaviest. */
  warmup: number;
  elapsed: number;
  measured: number;
  deltas: number[];
  done: boolean;
}

export function createFrameMeter(warmup: number): FrameMeter {
  return { warmup, elapsed: 0, measured: 0, deltas: [], done: false };
}

/**
 * Adds one frame. Once MEASURE_SECONDS of frames after the warm-up are collected, returns the frame rate of the
 * median frame (a few stalls of the page do not count as a slow GPU), otherwise undefined.
 */
export function addFrame(meter: FrameMeter, delta: number): number | undefined {
  if (meter.done || delta <= 0 || delta > MAX_COUNTED_FRAME) {
    return undefined;
  }
  meter.elapsed += delta;
  if (meter.elapsed <= meter.warmup) {
    return undefined;
  }
  meter.deltas.push(delta);
  meter.measured += delta;
  if (meter.measured < MEASURE_SECONDS) {
    return undefined;
  }
  meter.done = true;
  const sorted = [...meter.deltas].sort((x, y) => x - y);
  const median = sorted[Math.floor(sorted.length / 2)] ?? delta;
  meter.deltas = [];
  return 1 / median;
}

export interface TierSettings {
  /** Device pixel ratio range for the canvas. */
  dpr: [number, number];
  antialias: boolean;
  movingHeads: number;
  laserFans: number;
  crowd: number;
  hazeLayers: number;
  confetti: number;
  /** Real (dynamic) lights; everything else is emissive or additive. */
  realLights: number;
}

export const TIER_SETTINGS: Record<Exclude<SceneTier, 'poster'>, TierSettings> = {
  high: { dpr: [1, 1.5], antialias: true, movingHeads: 8, laserFans: 3, crowd: 340, hazeLayers: 4, confetti: 420, realLights: 3 },
  low: { dpr: [1, 1.25], antialias: false, movingHeads: 4, laserFans: 1, crowd: 140, hazeLayers: 2, confetti: 160, realLights: 1 },
};
