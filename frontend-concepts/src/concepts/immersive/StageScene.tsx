import { Canvas, useFrame } from '@react-three/fiber';
import { useMemo, useRef } from 'react';
import {
  AdditiveBlending,
  CanvasTexture,
  Color,
  DoubleSide,
  Object3D,
  type Group,
  type InstancedMesh,
} from 'three';
import { seededRandom } from '../../shared/domain/random';
import type { SceneProps } from '../../shared/ui/Scene3D';
import { useDisposeOnChange } from '../../shared/ui/threeResources';

export interface StageSceneProps {
  /** Colours of the current event: the light beams change with the event. */
  palette: readonly [string, string, string];
}

/**
 * Immersive hero: a concert stage seen from the crowd. Light beams sweep over a moving crowd in haze.
 * While the page scrolls, the camera rises and moves back (depth). All glow is additive blending,
 * no post-processing.
 */
export default function StageScene({ animate, palette }: SceneProps & StageSceneProps) {
  return (
    <Canvas
      dpr={[1, 1.5]}
      camera={{ position: [0, 1.2, 9], fov: 48 }}
      frameloop={animate ? 'always' : 'demand'}
      gl={{ antialias: true, alpha: true }}
      onCreated={({ camera }) => camera.lookAt(0, LOOK_AT_Y, -6)}
      aria-hidden="true"
    >
      <fog attach="fog" args={['#0d0716', 14, 32]} />
      <ambientLight intensity={0.15} />
      <ScrollCamera enabled={animate} />
      <Stage color={palette[0]} />
      <Beams palette={palette} animate={animate} />
      <Crowd animate={animate} />
      <Haze color={palette[1]} animate={animate} />
    </Canvas>
  );
}

function Stage({ color }: { color: string }) {
  const glow = useMemo(() => radialGlow(color), [color]);
  useDisposeOnChange(glow);
  return (
    <group position={[0, -1.2, -6]}>
      <mesh position={[0, 0.4, 0]}>
        <boxGeometry args={[12, 0.8, 4]} />
        <meshStandardMaterial color="#120b1e" roughness={0.6} />
      </mesh>
      {/* LED wall behind the stage: a soft glowing panel */}
      <mesh position={[0, 3.2, -1.8]}>
        <planeGeometry args={[11, 4.8]} />
        <meshBasicMaterial color={color} transparent opacity={0.1} toneMapped={false} />
      </mesh>
      <mesh position={[0, 3.2, -1.7]}>
        <planeGeometry args={[16, 9]} />
        <meshBasicMaterial map={glow} transparent depthWrite={false} blending={AdditiveBlending} toneMapped={false} />
      </mesh>
      <pointLight position={[0, 3, 1]} intensity={30} color={color} distance={16} />
    </group>
  );
}

function beamTexture(): CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = 4;
  canvas.height = 256;
  const context = canvas.getContext('2d');
  if (context) {
    const gradient = context.createLinearGradient(0, 0, 0, 256);
    gradient.addColorStop(0, 'rgba(255,255,255,0)');
    gradient.addColorStop(0.6, 'rgba(255,255,255,0.45)');
    gradient.addColorStop(1, 'rgba(255,255,255,1)');
    context.fillStyle = gradient;
    context.fillRect(0, 0, 4, 256);
  }
  return new CanvasTexture(canvas);
}

function radialGlow(color: string): CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 256;
  const context = canvas.getContext('2d');
  if (context) {
    const rgb = new Color(color);
    const gradient = context.createRadialGradient(128, 128, 0, 128, 128, 128);
    gradient.addColorStop(0, `rgba(${rgb.r * 255},${rgb.g * 255},${rgb.b * 255},0.7)`);
    gradient.addColorStop(1, 'rgba(0,0,0,0)');
    context.fillStyle = gradient;
    context.fillRect(0, 0, 256, 256);
  }
  return new CanvasTexture(canvas);
}

const BEAMS = [-4.5, -2.2, 0, 2.2, 4.5];

function Beams({ palette, animate }: { palette: readonly [string, string, string]; animate: boolean }) {
  const texture = useMemo(() => beamTexture(), []);
  useDisposeOnChange(texture);
  const beams = useRef<(Group | null)[]>([]);
  useFrame(({ clock }) => {
    if (!animate) {
      return;
    }
    const time = clock.getElapsedTime();
    beams.current.forEach((beam, index) => {
      if (beam) {
        beam.rotation.z = Math.sin(time * 0.5 + index * 1.3) * 0.45;
        beam.rotation.x = -0.35 + Math.cos(time * 0.35 + index) * 0.12;
      }
    });
  });
  return (
    <group position={[0, 6.4, -7]}>
      {BEAMS.map((x, index) => (
        // the group is the lamp: it rotates around the tip of the cone
        <group
          key={x}
          ref={(group) => {
            beams.current[index] = group;
          }}
          position={[x, 0, 0]}
          rotation={[-0.35, 0, (index - 2) * 0.18]}
        >
          <mesh position={[0, -5, 0]}>
            <coneGeometry args={[1.6, 10, 32, 1, true]} />
            <meshBasicMaterial
              color={palette[index % 3]}
              map={texture}
              transparent
              opacity={0.8}
              side={DoubleSide}
              depthWrite={false}
              blending={AdditiveBlending}
              toneMapped={false}
            />
          </mesh>
        </group>
      ))}
    </group>
  );
}

const CROWD = 320;

function Crowd({ animate }: { animate: boolean }) {
  const mesh = useRef<InstancedMesh>(null);
  const people = useMemo(() => {
    const random = seededRandom(11);
    return Array.from({ length: CROWD }, (_, index) => ({
      x: (random() - 0.5) * 18,
      z: -2.5 - random() * 4,
      height: 0.45 + random() * 0.25,
      phase: index * 0.37,
      speed: 2 + random() * 2.5,
    }));
  }, []);
  const dummy = useMemo(() => new Object3D(), []);

  useFrame(({ clock }) => {
    const instances = mesh.current;
    if (!instances) {
      return;
    }
    const time = animate ? clock.getElapsedTime() : 0;
    people.forEach((person, index) => {
      const jump = Math.max(0, Math.sin(time * person.speed + person.phase)) * 0.08;
      dummy.position.set(person.x, -2.1 + person.height / 2 + jump, person.z);
      dummy.scale.set(0.16, person.height, 0.16);
      dummy.updateMatrix();
      instances.setMatrixAt(index, dummy.matrix);
    });
    instances.instanceMatrix.needsUpdate = true;
  });

  return (
    <instancedMesh ref={mesh} args={[undefined, undefined, CROWD]}>
      <capsuleGeometry args={[0.5, 1, 4, 8]} />
      <meshStandardMaterial color="#07040d" emissive="#1a0b2e" emissiveIntensity={0.6} roughness={1} />
    </instancedMesh>
  );
}

const HAZE = 500;

function Haze({ color, animate }: { color: string; animate: boolean }) {
  const group = useRef<Group>(null);
  const positions = useMemo(() => {
    const random = seededRandom(13);
    const array = new Float32Array(HAZE * 3);
    for (let i = 0; i < HAZE; i++) {
      array[i * 3] = (random() - 0.5) * 20;
      array[i * 3 + 1] = random() * 7 - 1;
      array[i * 3 + 2] = -random() * 10;
    }
    return array;
  }, []);
  const tint = useMemo(() => new Color(color).lerp(new Color('#ffffff'), 0.4), [color]);
  useFrame((_, delta) => {
    if (animate && group.current) {
      group.current.position.y = (group.current.position.y + delta * 0.15) % 1;
    }
  });
  return (
    <group ref={group}>
      <points>
        <bufferGeometry>
          <bufferAttribute attach="attributes-position" args={[positions, 3]} />
        </bufferGeometry>
        <pointsMaterial size={0.05} color={tint} transparent opacity={0.6} depthWrite={false} blending={AdditiveBlending} />
      </points>
    </group>
  );
}

/** The camera looks over the crowd at the stage: the crowd stays at the bottom edge of the picture. */
const LOOK_AT_Y = 2.4;

/** Scroll = depth: the camera rises and moves back as the page scrolls; eased, never jumps. */
function ScrollCamera({ enabled }: { enabled: boolean }) {
  useFrame(({ camera }, delta) => {
    if (!enabled) {
      return;
    }
    const progress = Math.min(window.scrollY / window.innerHeight, 1);
    const ease = 1 - Math.exp(-delta * 3);
    camera.position.y += (1.2 + progress * 2.5 - camera.position.y) * ease;
    camera.position.z += (9 + progress * 3 - camera.position.z) * ease;
    camera.lookAt(0, LOOK_AT_Y - progress * 0.5, -6);
  });
  return null;
}
