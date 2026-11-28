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
import { seededRandom } from '../shared/domain/random';
import type { SceneProps } from '../shared/ui/Scene3D';
import { useDisposeOnChange } from '../shared/ui/threeResources';
import { LedScreen, Performer, ShowClock } from './LivePerformance';
import { audienceMotion, useShowTime } from './showTime';

export interface StageSceneProps {
  /** Colours of the current event: screens and moving heads change together. */
  palette: readonly [string, string, string];
}

/**
 * A deliberately cinematic concert stage rather than a physically exact hall. Geometry, lighting rigs,
 * speakers, screens and layered haze give the image believable scale without a heavy model download.
 */
export default function StageScene({ animate, compact, palette, onLowPerformance }: SceneProps & StageSceneProps) {
  return (
    <Canvas
      dpr={compact ? 1 : [1, 1.5]}
      camera={{ position: [0, 1.15, 10], fov: 47 }}
      frameloop={animate ? 'always' : 'demand'}
      gl={{ antialias: true, alpha: true, powerPreference: 'high-performance' }}
      shadows={compact ? false : 'soft'}
      onCreated={({ camera, gl }) => {
        camera.lookAt(0, LOOK_AT_Y, -7);
        gl.toneMappingExposure = 1.15;
      }}
      aria-hidden="true"
    >
      <ShowClock animate={animate}>
      <PerformanceGuard animate={animate} onSlow={onLowPerformance} />
      <fogExp2 attach="fog" args={['#0b0612', 0.025]} />
      <ambientLight intensity={0.7} color="#b7a5cd" />
      <directionalLight
        castShadow
        position={[4, 9, 5]}
        intensity={1.4}
        color="#e8ddff"
        shadow-mapSize-width={1024}
        shadow-mapSize-height={1024}
        shadow-camera-near={1}
        shadow-camera-far={28}
        shadow-camera-left={-10}
        shadow-camera-right={10}
        shadow-camera-top={10}
        shadow-camera-bottom={-6}
      />
      <pointLight position={[-5, 2.5, -4]} intensity={18} distance={15} color={palette[1]} />
      <pointLight position={[5, 2.5, -5]} intensity={16} distance={15} color={palette[0]} />
      <mesh position={[0, -2.05, -6]} rotation={[-Math.PI / 2, 0, 0]} receiveShadow>
        <planeGeometry args={[32, 28]} />
        <meshStandardMaterial color="#08050d" roughness={0.92} metalness={0.08} />
      </mesh>
      <ViewerCamera enabled={animate} compact={compact} />
      <Stage palette={palette} />
      <Performer color={palette[1]} />
      <MovingHeads palette={palette} animate={animate} />
      <Crowd count={compact ? 80 : CROWD} />
      <Atmosphere color={palette[1]} animate={animate} />
      </ShowClock>
    </Canvas>
  );
}

/** Sample after warm-up; sustained frames below ~22 FPS switch to the animated CSS fallback. */
function PerformanceGuard({ animate, onSlow }: { animate: boolean; onSlow: () => void }) {
  const sample = useRef({ elapsed: 0, frames: 0, duration: 0, reported: false });
  useFrame((_, delta) => {
    const state = sample.current;
    if (!animate || delta > .5 || state.reported) return;
    state.elapsed += delta;
    if (state.elapsed < 4) return;
    state.frames++;
    state.duration += delta;
    if (state.duration > 4) {
      if (state.duration / state.frames > .045) { state.reported = true; onSlow(); }
      state.frames = 0;
      state.duration = 0;
    }
  });
  return null;
}

function Stage({ palette }: { palette: readonly [string, string, string] }) {
  const glow = useMemo(() => radialGlow(palette[0]), [palette]);
  useDisposeOnChange(glow);
  return (
    <group position={[0, -1.35, -7]}>
      <mesh position={[0, 0.4, 0]} castShadow receiveShadow>
        <boxGeometry args={[12.8, 0.8, 4.6]} />
        <meshStandardMaterial color="#14101a" roughness={0.58} metalness={0.3} />
      </mesh>
      <mesh position={[0, 0.86, 0.25]} receiveShadow>
        <boxGeometry args={[7.5, 0.12, 3.3]} />
        <meshStandardMaterial color="#28212f" roughness={0.38} metalness={0.55} />
      </mesh>

      <StageTruss />
      <SpeakerStack x={-5.65} />
      <SpeakerStack x={5.65} />

      <mesh position={[0, 3.45, -2.18]}>
        <boxGeometry args={[9.2, 4.25, 0.18]} />
        <meshStandardMaterial color="#050309" roughness={0.35} metalness={0.55} />
      </mesh>
      <LedScreen palette={palette} />
      <mesh position={[0, 3.45, -1.98]}>
        <planeGeometry args={[12, 7]} />
        <meshBasicMaterial map={glow} transparent opacity={0.8} depthWrite={false} blending={AdditiveBlending} toneMapped={false} />
      </mesh>
      {[-3.2, 0, 3.2].map((x, index) => (
        <mesh key={x} position={[x, 3.45, -1.9]}>
          <planeGeometry args={[0.08, 3.45]} />
          <meshBasicMaterial color={palette[index % palette.length]} transparent opacity={0.8} toneMapped={false} />
        </mesh>
      ))}
    </group>
  );
}

function StageTruss() {
  return (
    <group>
      {[-5.8, 5.8].map((x) => (
        <group key={x} position={[x, 3.65, -1.25]}>
          <mesh>
            <boxGeometry args={[0.18, 6.2, 0.18]} />
            <meshStandardMaterial color="#393340" roughness={0.35} metalness={0.85} />
          </mesh>
          {[-2.6, -1.3, 0, 1.3, 2.6].map((y) => (
            <mesh key={y} position={[0, y, 0]} rotation={[0, 0, Math.PI / 4]}>
              <boxGeometry args={[0.11, 1.1, 0.11]} />
              <meshStandardMaterial color="#57505e" roughness={0.3} metalness={0.9} />
            </mesh>
          ))}
        </group>
      ))}
      <mesh position={[0, 6.68, -1.25]}>
        <boxGeometry args={[11.8, 0.2, 0.2]} />
        <meshStandardMaterial color="#4b4551" roughness={0.3} metalness={0.9} />
      </mesh>
    </group>
  );
}

function SpeakerStack({ x }: { x: number }) {
  return (
    <group position={[x, 2.15, -0.8]} rotation={[0, 0, x < 0 ? -0.05 : 0.05]}>
      {[0, 0.82, 1.64, 2.46].map((y) => (
        <mesh key={y} position={[0, y, 0]} castShadow>
          <boxGeometry args={[0.9, 0.72, 0.72]} />
          <meshStandardMaterial color="#08070a" roughness={0.72} metalness={0.25} />
        </mesh>
      ))}
    </group>
  );
}

function beamTexture(): CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = 32;
  canvas.height = 256;
  const context = canvas.getContext('2d');
  if (context) {
    const gradient = context.createLinearGradient(0, 0, 0, canvas.height);
    // CanvasTexture is flipped vertically: the cone tip samples the bottom of this canvas.
    gradient.addColorStop(0, 'rgba(255,255,255,0)');
    gradient.addColorStop(0.28, 'rgba(255,255,255,0.06)');
    gradient.addColorStop(0.72, 'rgba(255,255,255,0.3)');
    gradient.addColorStop(1, 'rgba(255,255,255,0.9)');
    context.fillStyle = gradient;
    context.fillRect(0, 0, canvas.width, canvas.height);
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
    gradient.addColorStop(0, `rgba(${rgb.r * 255},${rgb.g * 255},${rgb.b * 255},0.72)`);
    gradient.addColorStop(0.4, `rgba(${rgb.r * 255},${rgb.g * 255},${rgb.b * 255},0.24)`);
    gradient.addColorStop(1, 'rgba(0,0,0,0)');
    context.fillStyle = gradient;
    context.fillRect(0, 0, 256, 256);
  }
  return new CanvasTexture(canvas);
}

const LIGHTS = [-4.8, -2.4, 0, 2.4, 4.8];

function MovingHeads({ palette, animate }: { palette: readonly [string, string, string]; animate: boolean }) {
  const showTime = useShowTime();
  const texture = useMemo(() => beamTexture(), []);
  useDisposeOnChange(texture);
  const lights = useRef<(Group | null)[]>([]);
  const lightTargets = useMemo(() => LIGHTS.map(() => {
    const target = new Object3D();
    target.position.set(0, -10, 0);
    return target;
  }), []);
  useFrame(() => {
    if (!animate) {
      return;
    }
    const time = showTime.current;
    lights.current.forEach((light, index) => {
      if (light) {
        light.rotation.z = (index - 2) * 0.12 + Math.sin(time * 0.9 + index * 1.1) * 0.48;
        light.rotation.x = .12 + Math.cos(time * 0.65 + index) * 0.2;
      }
    });
  });
  return (
    <group position={[0, 5.35, -7.15]}>
      {LIGHTS.map((x, index) => {
        const color = palette[index % palette.length];
        return (
          <group
            key={x}
            ref={(group) => {
              lights.current[index] = group;
            }}
            position={[x, 0, 0]}
            rotation={[0, 0, (index - 2) * 0.08]}
          >
            <mesh position={[0, 0.04, 0]} castShadow>
              <cylinderGeometry args={[0.28, 0.4, 0.62, 16]} />
              <meshStandardMaterial color="#111017" roughness={0.28} metalness={0.75} />
            </mesh>
            <mesh position={[0, -0.29, 0]} rotation={[Math.PI / 2, 0, 0]}>
              <torusGeometry args={[0.28, 0.055, 8, 20]} />
              <meshBasicMaterial color={color} toneMapped={false} />
            </mesh>
            <spotLight color={color} intensity={32} distance={18} angle={.22} penumbra={1}
              target={lightTargets[index]} />
            {lightTargets[index] && <primitive object={lightTargets[index]} />}
            <mesh position={[0, -5.65, 0]}>
              <coneGeometry args={[1.35, 11.3, 32, 1, true]} />
              <meshBasicMaterial
                color={color}
                map={texture}
                transparent
                opacity={0.65}
                fog={false}
                side={DoubleSide}
                depthWrite={false}
                blending={AdditiveBlending}
                toneMapped={false}
              />
            </mesh>
          </group>
        );
      })}
    </group>
  );
}

const CROWD = 260;

function Crowd({ count }: { count: number }) {
  const showTime = useShowTime();
  const bodies = useRef<InstancedMesh>(null);
  const heads = useRef<InstancedMesh>(null);
  const arms = useRef<InstancedMesh>(null);
  const people = useMemo(() => {
    const random = seededRandom(11);
    return Array.from({ length: count }, (_, index) => ({
      x: (random() - 0.5) * 18,
      z: 1.5 - random() * 5,
      height: 0.58 + random() * 0.42,
      width: 0.13 + random() * 0.08,
      phase: index * 0.37,
      sway: random() * 0.16 + 0.08,
      dancing: index % 3,
    }));
  }, [count]);
  const dummy = useMemo(() => new Object3D(), []);

  useFrame(() => {
    const bodyMesh = bodies.current;
    const headMesh = heads.current;
    if (!bodyMesh || !headMesh) {
      return;
    }
    const time = showTime.current;
    people.forEach((person, index) => {
      // Small human timing differences, while everyone follows the same audience groove.
      const rhythm = audienceMotion(time + Math.sin(person.phase) * .06);
      const bounce = rhythm.bounce * (person.dancing === 0 ? .2 : .055);
      const sway = rhythm.sway * person.sway;
      dummy.position.set(person.x + sway * .25, -1.82 + person.height * 0.5 + bounce, person.z);
      dummy.rotation.set(0, 0, -sway);
      dummy.scale.set(person.width, person.height, person.width);
      dummy.updateMatrix();
      bodyMesh.setMatrixAt(index, dummy.matrix);

      dummy.position.set(person.x + sway * (person.height * .85 + .25), -1.82 + person.height * 1.35 + bounce, person.z);
      dummy.rotation.set(0, 0, 0);
      dummy.scale.setScalar(person.width * 0.86);
      dummy.updateMatrix();
      headMesh.setMatrixAt(index, dummy.matrix);
      for (let side = 0; side < 2; side++) {
        const direction = side === 0 ? -1 : 1;
        const raised = person.dancing === 1 ? 2.3 + Math.sin(time * 1.8 + person.phase) * .35 : .2;
        dummy.rotation.set(0, 0, direction * raised);
        dummy.scale.set(.07, .48, .07);
        dummy.position.set(person.x + sway * .65 + direction * .17 + Math.sin(direction * raised) * .22,
          -1.82 + person.height * 1.05 + bounce - Math.cos(raised) * .22, person.z);
        dummy.updateMatrix();
        arms.current?.setMatrixAt(index * 2 + side, dummy.matrix);
      }
    });
    bodyMesh.instanceMatrix.needsUpdate = true;
    headMesh.instanceMatrix.needsUpdate = true;
    if (arms.current) arms.current.instanceMatrix.needsUpdate = true;
  });

  return (
    <group>
      <instancedMesh ref={arms} args={[undefined, undefined, count * 2]}>
        <capsuleGeometry args={[.5, .7, 3, 6]} /><meshStandardMaterial color="#30233c" roughness={.9} />
      </instancedMesh>
      <instancedMesh ref={bodies} args={[undefined, undefined, count]}>
        <capsuleGeometry args={[0.5, 0.7, 3, 6]} />
        <meshStandardMaterial color="#20172c" emissive="#342044" emissiveIntensity={0.5} roughness={0.92} />
      </instancedMesh>
      <instancedMesh ref={heads} args={[undefined, undefined, count]}>
        <sphereGeometry args={[0.5, 7, 6]} />
        <meshStandardMaterial color="#09070c" roughness={0.96} />
      </instancedMesh>
    </group>
  );
}

const DUST = 220;

function Atmosphere({ color, animate }: { color: string; animate: boolean }) {
  const showTime = useShowTime();
  const haze = useRef<Group>(null);
  const glow = useMemo(() => radialGlow(color), [color]);
  useDisposeOnChange(glow);
  const positions = useMemo(() => {
    const random = seededRandom(13);
    const array = new Float32Array(DUST * 3);
    for (let i = 0; i < DUST; i++) {
      array[i * 3] = (random() - 0.5) * 20;
      array[i * 3 + 1] = random() * 7 - 1;
      array[i * 3 + 2] = -random() * 12;
    }
    return array;
  }, []);
  useFrame(() => {
    if (animate && haze.current) {
      haze.current.position.y = Math.sin(showTime.current * 0.45) * 0.4;
      haze.current.position.x = Math.sin(showTime.current * .25) * 1.3;
      haze.current.rotation.z = Math.sin(showTime.current * 0.18) * 0.08;
    }
  });
  return (
    <group ref={haze}>
      {([
        [-4.5, 2.2, -4, 0.1],
        [4.2, 1.4, -7, -0.08],
        [0, 3.6, -10, 0],
      ] as const).map(([x, y, z, rotation], index) => (
        <mesh key={index} position={[x, y, z]} rotation={[0, 0, rotation]}>
          <planeGeometry args={[11, 7]} />
          <meshBasicMaterial
            map={glow}
            transparent
            opacity={0.2}
            depthWrite={false}
            blending={AdditiveBlending}
            toneMapped={false}
          />
        </mesh>
      ))}
      <points>
        <bufferGeometry>
          <bufferAttribute attach="attributes-position" args={[positions, 3]} />
        </bufferGeometry>
        <pointsMaterial size={0.035} color="#e8ddff" transparent opacity={0.22} depthWrite={false} />
      </points>
    </group>
  );
}

const LOOK_AT_Y = 1.8;

/** The visitor shares the crowd's rhythm, with a level horizon and a gentler vertical bounce. */
function ViewerCamera({ enabled, compact }: { enabled: boolean; compact: boolean }) {
  const showTime = useShowTime();
  useFrame(({ camera, pointer }, delta) => {
    if (!enabled) {
      return;
    }
    const progress = Math.min(window.scrollY / window.innerHeight, 1);
    const time = showTime.current;
    const strength = compact ? 0.6 : 1;
    const rhythm = audienceMotion(time);
    const sway = rhythm.sway * .32 * strength;
    const breathing = rhythm.bounce * .035 * strength;
    const ease = 1 - Math.exp(-Math.min(delta, 0.05) * 7);
    const pointerOffset = compact ? 0 : pointer.x * 0.15;
    camera.position.x += (sway + pointerOffset - camera.position.x) * ease;
    camera.position.y += (1.15 + progress * 2.1 + breathing - camera.position.y) * ease;
    camera.position.z += (10 + progress * 2.5 - camera.position.z) * ease;
    camera.lookAt(0, LOOK_AT_Y - progress * 0.35, -7);
  });
  return null;
}
