import { useFrame } from '@react-three/fiber';
import { useEffect, useLayoutEffect, useMemo, useRef } from 'react';
import { Color, Object3D, type InstancedMesh, type MeshBasicMaterial, type PointLight } from 'three';
import { useShow } from './showContext';
import { FLOOR_Y, STAGE_FRONT, STAGE_TOP, TRUSS_Y, TRUSS_Z } from './layout';
import type { StagePalette } from './textures';

const STAGE_WIDTH = 17;
const TRUSS_HALF = 8.6;

/** Box truss: four chords and zig-zag braces, built once as instances (never updated per frame). */
function Truss({ from, to, vertical = false }: { from: [number, number, number]; to: [number, number, number]; vertical?: boolean }) {
  const braces = useRef<InstancedMesh>(null);
  const length = Math.hypot(to[0] - from[0], to[1] - from[1], to[2] - from[2]);
  const segments = Math.max(2, Math.round(length / 0.55));
  const size = 0.38;
  useLayoutEffect(() => {
    const mesh = braces.current;
    if (!mesh) {
      return;
    }
    const dummy = new Object3D();
    const step = length / segments;
    let index = 0;
    for (let segment = 0; segment < segments; segment++) {
      for (const side of [-1, 1]) {
        dummy.position.set(-length / 2 + (segment + 0.5) * step, 0, (side * size) / 2);
        dummy.rotation.set(0, 0, (segment % 2 === 0 ? 1 : -1) * Math.atan2(size, step));
        dummy.scale.set(Math.hypot(size, step), 1, 1);
        dummy.updateMatrix();
        mesh.setMatrixAt(index++, dummy.matrix);
      }
    }
    mesh.instanceMatrix.needsUpdate = true;
  }, [length, segments]);
  const centre: [number, number, number] = [(from[0] + to[0]) / 2, (from[1] + to[1]) / 2, (from[2] + to[2]) / 2];
  return (
    <group position={centre} rotation={[0, 0, vertical ? Math.PI / 2 : 0]}>
      {(
        [
          [size / 2, size / 2],
          [size / 2, -size / 2],
          [-size / 2, size / 2],
          [-size / 2, -size / 2],
        ] as const
      ).map(([y, z]) => (
        <mesh key={`${y}${z}`} position={[0, y, z]}>
          <boxGeometry args={[length, 0.05, 0.05]} />
          <meshStandardMaterial color="#4a4552" roughness={0.3} metalness={0.9} />
        </mesh>
      ))}
      <instancedMesh ref={braces} args={[undefined, undefined, segments * 2]}>
        <boxGeometry args={[1, 0.03, 0.03]} />
        <meshStandardMaterial color="#3a3541" roughness={0.35} metalness={0.9} />
      </instancedMesh>
    </group>
  );
}

/** Line-array speakers hanging beside the stage, slightly curved like real ones. */
function LineArray({ x }: { x: number }) {
  return (
    <group position={[x, 5.4, -6.6]}>
      {Array.from({ length: 7 }, (_, index) => (
        <mesh key={index} position={[0, -index * 0.42, index * index * 0.012]} rotation={[-index * 0.05, 0, 0]}>
          <boxGeometry args={[1.1, 0.38, 0.6]} />
          <meshStandardMaterial color="#09080b" roughness={0.7} metalness={0.3} />
        </mesh>
      ))}
    </group>
  );
}

/**
 * The venue: floor, stage deck with a light edge, truss towers and line arrays, and the few real lights.
 * The high tier has three lights (two colour washes from the sides and a key light on the booth), the low tier one.
 */
export function StageSet({ palette, realLights }: { palette: StagePalette; realLights: number }) {
  const show = useShow();
  const left = useRef<PointLight>(null);
  const right = useRef<PointLight>(null);
  const edge = useRef<MeshBasicMaterial>(null);
  const colors = useMemo(() => ({ a: new Color(), b: new Color() }), []);
  useEffect(() => {
    colors.a.set(palette[0]);
    colors.b.set(palette[1]);
  }, [palette, colors]);

  useFrame(() => {
    const beat = show.current.beat;
    const drive = beat.section === 'drop' ? 1 : 0.55 + 0.35 * beat.build;
    if (left.current) {
      left.current.intensity = (40 + 50 * beat.kick * drive + 120 * beat.flash) * drive;
    }
    if (right.current) {
      right.current.intensity = (30 + 40 * beat.kick * drive + 120 * beat.flash) * drive;
    }
    if (edge.current) {
      edge.current.color.copy(colors.a).lerp(colors.b, 0.5 + 0.5 * Math.sin(beat.beats * 0.5)).multiplyScalar(0.6 + 0.6 * beat.kick);
    }
  });

  return (
    <group>
      <ambientLight intensity={0.35} color="#6d5a94" />
      <pointLight ref={left} position={realLights > 1 ? [-6, 4.5, -5] : [0, 4.5, -4.5]} color={palette[0]} distance={22} decay={1.6} />
      {realLights > 1 && <pointLight ref={right} position={[6, 4.5, -5]} color={palette[1]} distance={22} decay={1.6} />}
      {realLights > 2 && <pointLight position={[0, 2.5, -5]} color="#d9ccff" intensity={14} distance={8} decay={1.8} />}

      {/* floor: dark and a little glossy, so the lights leave a sheen */}
      <mesh position={[0, FLOOR_Y, -2]} rotation={[-Math.PI / 2, 0, 0]}>
        <planeGeometry args={[60, 40]} />
        <meshStandardMaterial color="#0b0810" roughness={0.55} metalness={0.35} />
      </mesh>
      {/* stage deck and its glowing front edge */}
      <mesh position={[0, (STAGE_TOP + FLOOR_Y) / 2, STAGE_FRONT - 2.6]}>
        <boxGeometry args={[STAGE_WIDTH, STAGE_TOP - FLOOR_Y, 5.2]} />
        <meshStandardMaterial color="#110d17" roughness={0.6} metalness={0.25} />
      </mesh>
      <mesh position={[0, STAGE_TOP - 0.06, STAGE_FRONT + 0.01]}>
        <planeGeometry args={[STAGE_WIDTH, 0.07]} />
        <meshBasicMaterial ref={edge} toneMapped={false} />
      </mesh>
      {/* barrier in front of the stage */}
      <mesh position={[0, FLOOR_Y + 0.55, STAGE_FRONT + 0.9]}>
        <boxGeometry args={[STAGE_WIDTH + 2, 1.1, 0.12]} />
        <meshStandardMaterial color="#1b1822" roughness={0.4} metalness={0.7} />
      </mesh>
      {/* truss: two towers and the bridge that carries the moving heads */}
      <Truss from={[-TRUSS_HALF, TRUSS_Y, TRUSS_Z]} to={[TRUSS_HALF, TRUSS_Y, TRUSS_Z]} />
      <Truss from={[-TRUSS_HALF, STAGE_TOP, TRUSS_Z]} to={[-TRUSS_HALF, TRUSS_Y, TRUSS_Z]} vertical />
      <Truss from={[TRUSS_HALF, STAGE_TOP, TRUSS_Z]} to={[TRUSS_HALF, TRUSS_Y, TRUSS_Z]} vertical />
      <LineArray x={-10.2} />
      <LineArray x={10.2} />
    </group>
  );
}
