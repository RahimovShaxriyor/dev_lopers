import { useFrame } from '@react-three/fiber';
import { useRef } from 'react';
import { addFrame, createFrameMeter } from '../../shared/ui/sceneQuality';
import { useShow } from './showContext';

/** Frames of the first moments of a drop are skipped too: the confetti and lasers are only starting. */
const SKIP_SECONDS_OF_DROP = 0.3;
/** Counted drop frames skipped on every new canvas: shader compilation (a canvas may mount in the middle of a drop). */
const WARMUP_SECONDS = 0.5;

/**
 * Measures the frame rate once, while the scene animates, and reports it (Scene3D lowers the tier if needed).
 * Only frames of a drop (all lasers, confetti, flashes: the heaviest moment of the show) are counted, so a canvas
 * that continues the show in a lighter section (showResume) still measures the next drop, not the groove.
 */
export function FrameRateProbe({ enabled, onFrameRate }: { enabled: boolean; onFrameRate: (fps: number) => void }) {
  const meter = useRef(createFrameMeter(WARMUP_SECONDS));
  const show = useShow();
  useFrame((_, delta) => {
    const { beat } = show.current;
    if (!enabled || beat.section !== 'drop' || beat.sinceDrop < SKIP_SECONDS_OF_DROP) {
      return;
    }
    const fps = addFrame(meter.current, delta);
    if (fps !== undefined) {
      onFrameRate(fps);
    }
  });
  return null;
}
