import { useFrame } from '@react-three/fiber';
import { useRef } from 'react';
import { addFrame, createFrameMeter } from '../../shared/ui/sceneQuality';
import { DROP_SECONDS_AFTER_START } from './beat';

/**
 * Measures the frame rate once, while the scene animates, and reports it (Scene3D lowers the tier if needed).
 * It measures the first drop (all lasers, confetti, flashes): the heaviest moment of the show.
 */
export function FrameRateProbe({ enabled, onFrameRate }: { enabled: boolean; onFrameRate: (fps: number) => void }) {
  const meter = useRef(createFrameMeter(DROP_SECONDS_AFTER_START + 0.3));
  useFrame((_, delta) => {
    if (!enabled) {
      return;
    }
    const fps = addFrame(meter.current, delta);
    if (fps !== undefined) {
      onFrameRate(fps);
    }
  });
  return null;
}
