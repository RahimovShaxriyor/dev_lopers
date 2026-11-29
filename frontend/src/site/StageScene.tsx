import { Canvas, useFrame, useThree } from '@react-three/fiber';
import { useEffect } from 'react';
import type { PerspectiveCamera } from 'three';
import type { SceneProps } from '../shared/ui/Scene3D';
import { TIER_SETTINGS } from '../shared/ui/sceneQuality';
import { Confetti } from './stage/Confetti';
import { Crowd } from './stage/Crowd';
import { DJ } from './stage/DJ';
import { FrameRateProbe } from './stage/FrameRateProbe';
import { Haze } from './stage/Haze';
import { Lasers } from './stage/Lasers';
import { LedWall } from './stage/LedWall';
import { MovingHeads } from './stage/MovingHeads';
import { ShowClock } from './stage/ShowClock';
import { useShow } from './stage/showContext';
import { StageSet } from './stage/StageSet';
import type { StagePalette } from './stage/textures';

export interface StageSceneProps {
  /** Colours of the current event: LED wall, beams, lasers and washes change with the event. */
  palette: StagePalette;
}

const BACKGROUND = '#07040c';

/**
 * Hero background: a club / festival stage at night seen from inside the crowd. Moving heads sweep through
 * haze, lasers fan over the crowd in the drop, the LED wall and the DJ follow a 124 BPM show clock, the crowd
 * bounces and raises hands, confetti flies when the drop starts. No audio and no post-processing: glow is
 * additive geometry, motion is mostly computed in shaders. The quality tier decides how much of it is drawn.
 */
export default function StageScene({ animate, still, tier, onFrameRate, palette }: SceneProps & StageSceneProps) {
  const settings = TIER_SETTINGS[tier];
  return (
    <Canvas
      dpr={settings.dpr}
      camera={{ position: [0, 0.6, 10], fov: 50, near: 0.5, far: 80 }}
      frameloop={animate ? 'always' : 'demand'}
      gl={{ antialias: settings.antialias, alpha: false, powerPreference: 'default' }}
      aria-hidden="true"
    >
      <color attach="background" args={[BACKGROUND]} />
      <fog attach="fog" args={[BACKGROUND, 16, 46]} />
      <ShowClock key={String(still)} animate={animate} still={still}>
        <FrameRateProbe enabled={animate} onFrameRate={onFrameRate} />
        <Redraw palette={palette} />
        <ViewerCamera animate={animate} />
        <StageSet palette={palette} realLights={settings.realLights} />
        <LedWall palette={palette} tier={tier} />
        <DJ palette={palette} />
        <MovingHeads count={settings.movingHeads} palette={palette} tier={tier} animate={animate} />
        <Lasers fans={settings.laserFans} palette={palette} tier={tier} />
        <Haze layers={settings.hazeLayers} palette={palette} tier={tier} />
        <Crowd count={settings.crowd} palette={palette} tier={tier} />
        <Confetti count={settings.confetti} palette={palette} />
      </ShowClock>
    </Canvas>
  );
}

/** A still scene (reduced motion, paused, offscreen) is drawn again when the event colours change. */
function Redraw({ palette }: { palette: StagePalette }) {
  const invalidate = useThree((state) => state.invalidate);
  useEffect(() => invalidate(), [palette, invalidate]);
  return null;
}

/**
 * The camera looks over the heads at the stage. Portrait screens look lower, so the rig fills the top of the
 * picture (instead of empty sky) and the crowd sits under the hero text.
 */
const LOOK_AT = { y: 2.6, portraitY: 0.6, z: -8 };
const lookAtY = (aspect: number) => (aspect < 1 ? LOOK_AT.portraitY : LOOK_AT.y);

/**
 * The visitor stands in the crowd: a slight bob with the beat and a gentle follow of the pointer; while the
 * page scrolls the camera rises and moves back. Portrait screens get a wider lens so the stage still fits.
 */
function ViewerCamera({ animate }: { animate: boolean }) {
  const show = useShow();
  const get = useThree((state) => state.get);
  const aspect = useThree((state) => state.size.width / Math.max(state.size.height, 1));
  useEffect(() => {
    const camera = get().camera as PerspectiveCamera;
    camera.fov = aspect < 1 ? 50 + (1 - aspect) * 24 : 50;
    camera.updateProjectionMatrix();
    camera.lookAt(0, lookAtY(aspect), LOOK_AT.z);
  }, [get, aspect]);

  useFrame(({ camera, pointer }, delta) => {
    if (!animate) {
      return;
    }
    const beat = show.current.beat;
    const progress = Math.min(window.scrollY / window.innerHeight, 1);
    const ease = 1 - Math.exp(-Math.min(delta, 0.1) * 3);
    const bob = Math.pow(Math.abs(Math.sin(Math.PI * beat.beats)), 2) * 0.03 * (beat.section === 'drop' ? 1 : 0.4);
    const x = aspect < 1 ? 0 : pointer.x * 0.5;
    camera.position.x += (x - camera.position.x) * ease;
    camera.position.y += (0.6 + bob + progress * 2.4 - camera.position.y) * ease;
    camera.position.z += (10 + progress * 3 - camera.position.z) * ease;
    camera.lookAt(0, lookAtY(aspect) - progress * 0.6, LOOK_AT.z);
  });
  return null;
}
