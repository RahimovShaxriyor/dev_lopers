import { useFrame } from '@react-three/fiber';
import { useEffect, useMemo, useRef } from 'react';
import { AdditiveBlending, Color, type Group, type MeshBasicMaterial } from 'three';
import { useShow } from './showContext';
import { STAGE_TOP } from './layout';
import type { StagePalette } from './textures';

const SILHOUETTE = '#050308';

/**
 * The DJ booth in the middle of the stage and the DJ behind it, seen against the LED wall: a dark silhouette
 * nodding on the beat, one hand on the mixer, the other hand up when the drop comes.
 */
export function DJ({ palette }: { palette: StagePalette }) {
  const show = useShow();
  const body = useRef<Group>(null);
  const head = useRef<Group>(null);
  const leftArm = useRef<Group>(null);
  const rightArm = useRef<Group>(null);
  const strip = useRef<MeshBasicMaterial>(null);
  const stripColor = useMemo(() => new Color(), []);
  useEffect(() => {
    stripColor.set(palette[1]);
  }, [palette, stripColor]);

  useFrame(() => {
    const { beat, seconds } = show.current;
    const nod = Math.pow(1 - beat.beatPhase, 3);
    if (body.current) {
      body.current.position.y = -0.03 * nod;
      body.current.rotation.z = 0.04 * Math.sin((Math.PI * 2 * beat.beats) / 8);
    }
    if (head.current) {
      head.current.rotation.x = 0.22 * nod - 0.05;
      head.current.rotation.y = 0.25 * Math.sin(seconds * 0.4);
    }
    if (leftArm.current) {
      // working the mixer: small movements
      leftArm.current.rotation.x = -0.9 + 0.08 * Math.sin(seconds * 3.1);
      leftArm.current.rotation.z = -0.25 + 0.05 * Math.sin(seconds * 1.7);
    }
    if (rightArm.current) {
      // hand up for the first bars of the drop, pumping on the beat; otherwise on the decks
      const up = beat.section === 'drop' && beat.bar < 10 ? 1 : 0;
      rightArm.current.rotation.x = up ? -0.2 : -0.85 + 0.1 * Math.sin(seconds * 2.3);
      rightArm.current.rotation.z = up ? 2.75 - 0.25 * nod : 0.25;
    }
    if (strip.current) {
      strip.current.color.copy(stripColor).multiplyScalar(0.55 + 0.6 * beat.kick + beat.flash);
    }
  });

  return (
    <group position={[0, STAGE_TOP, -8.2]}>
      {/* booth */}
      <mesh position={[0, 0.55, 0.5]}>
        <boxGeometry args={[3.4, 1.1, 0.9]} />
        <meshStandardMaterial color="#0c0a10" roughness={0.45} metalness={0.5} />
      </mesh>
      <mesh position={[0, 0.82, 0.96]}>
        <planeGeometry args={[3.2, 0.06]} />
        <meshBasicMaterial ref={strip} toneMapped={false} />
      </mesh>
      {/* decks and mixer: small screens glowing on top */}
      {[-1.05, 0, 1.05].map((x) => (
        <mesh key={x} position={[x, 1.12, 0.45]} rotation={[-Math.PI / 2.4, 0, 0]}>
          <planeGeometry args={[x === 0 ? 0.5 : 0.7, 0.35]} />
          <meshBasicMaterial color="#8fb6ff" transparent opacity={0.35} blending={AdditiveBlending} depthWrite={false} toneMapped={false} />
        </mesh>
      ))}
      {/* the DJ */}
      <group ref={body}>
        <mesh position={[0, 1.15, 0]}>
          <capsuleGeometry args={[0.27, 0.75, 3, 10]} />
          <meshBasicMaterial color={SILHOUETTE} />
        </mesh>
        <group ref={head} position={[0, 1.95, 0]}>
          <mesh>
            <sphereGeometry args={[0.17, 14, 10]} />
            <meshBasicMaterial color={SILHOUETTE} />
          </mesh>
          {/* headphones */}
          <mesh rotation={[0, Math.PI / 2, 0]}>
            <torusGeometry args={[0.19, 0.025, 6, 18, Math.PI]} />
            <meshBasicMaterial color={SILHOUETTE} />
          </mesh>
          {[-0.17, 0.17].map((x) => (
            <mesh key={x} position={[x, -0.02, 0]} rotation={[0, 0, Math.PI / 2]}>
              <cylinderGeometry args={[0.07, 0.07, 0.06, 12]} />
              <meshBasicMaterial color={SILHOUETTE} />
            </mesh>
          ))}
        </group>
        {(
          [
            [leftArm, -0.32],
            [rightArm, 0.32],
          ] as const
        ).map(([ref, x]) => (
          <group key={x} ref={ref} position={[x, 1.62, 0]}>
            <mesh position={[0, -0.32, 0]}>
              <capsuleGeometry args={[0.07, 0.55, 3, 8]} />
              <meshBasicMaterial color={SILHOUETTE} />
            </mesh>
          </group>
        ))}
      </group>
    </group>
  );
}
