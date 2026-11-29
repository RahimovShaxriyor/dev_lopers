import { useFrame } from '@react-three/fiber';
import { useRef } from 'react';
import { addFrame, createFrameMeter } from '../../shared/ui/sceneQuality';

/** Measures the frame rate once, while the scene animates, and reports it (Scene3D lowers the tier if needed). */
export function FrameRateProbe({ enabled, onFrameRate }: { enabled: boolean; onFrameRate: (fps: number) => void }) {
  const meter = useRef(createFrameMeter());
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
