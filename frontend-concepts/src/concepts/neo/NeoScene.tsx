import { Float, RoundedBox } from '@react-three/drei';
import { Canvas, useFrame } from '@react-three/fiber';
import { useMemo, useRef } from 'react';
import { AdditiveBlending, CanvasTexture, Color, type Group, type Points } from 'three';
import { seededRandom } from '../../shared/domain/random';
import type { SceneProps } from '../../shared/ui/Scene3D';
import { canvasTexture, useDisposeOnChange } from '../../shared/ui/threeResources';

/**
 * Neo hero: a glass ticket inside glowing orbit rings and a field of light particles.
 * The camera follows the cursor a little (parallax). No post-processing: glow comes from emissive
 * materials and additive halo sprites, which is much cheaper.
 */
/** Texts printed on the ticket, in the page language. */
export interface NeoTicketLabels {
  subtitle: string;
  seat: string;
  place: string;
}

export default function NeoScene({ animate, labels }: SceneProps & { labels: NeoTicketLabels }) {
  return (
    <Canvas
      dpr={[1, 1.75]}
      camera={{ position: [0, 0, 7], fov: 40 }}
      frameloop={animate ? 'always' : 'demand'}
      gl={{ antialias: true, alpha: true, powerPreference: 'high-performance' }}
      // the hero text lies on top of the canvas: listen on the whole page so the parallax follows the cursor
      eventSource={document.body}
      eventPrefix="client"
      aria-hidden="true"
    >
      <ambientLight intensity={0.35} />
      <pointLight position={[4, 3, 5]} intensity={40} color="#a78bfa" />
      <pointLight position={[-5, -2, 3]} intensity={30} color="#22d3ee" />
      <CameraRig enabled={animate} />
      <Float enabled={animate} speed={1.4} rotationIntensity={0.35} floatIntensity={0.6}>
        <Ticket labels={labels} />
      </Float>
      <Rings animate={animate} />
      <Particles animate={animate} />
    </Canvas>
  );
}

function Ticket({ labels }: { labels: NeoTicketLabels }) {
  const face = useMemo(() => ticketFaceTexture(labels), [labels]);
  useDisposeOnChange(face);
  return (
    <group rotation={[0.18, -0.5, 0.06]}>
      <RoundedBox args={[3.2, 1.8, 0.08]} radius={0.12} smoothness={4}>
        <meshPhysicalMaterial color="#120d2a" metalness={0.4} roughness={0.25} clearcoat={1} clearcoatRoughness={0.2} />
      </RoundedBox>
      {/* printed front side of the ticket */}
      <mesh position={[0, 0, 0.045]}>
        <planeGeometry args={[3.1, 1.7]} />
        <meshBasicMaterial map={face} transparent toneMapped={false} />
      </mesh>
      <Halo color="#7c3aed" size={6} />
    </group>
  );
}

/** Draws the ticket face: neon frame, title, perforation and a QR-like block. Texts come in the page language. */
function ticketFaceTexture(labels: NeoTicketLabels): CanvasTexture {
  const width = 1024;
  const height = 560;
  const texture = canvasTexture(
    width,
    height,
    (context) => {
      const gradient = context.createLinearGradient(0, 0, width, height);
      gradient.addColorStop(0, 'rgba(124,58,237,0.55)');
      gradient.addColorStop(1, 'rgba(8,145,178,0.35)');
      context.fillStyle = gradient;
      roundRect(context, 8, 8, width - 16, height - 16, 36);
      context.fill();
      context.lineWidth = 6;
      context.strokeStyle = '#22d3ee';
      context.shadowColor = '#22d3ee';
      context.shadowBlur = 24;
      context.stroke();
      context.shadowBlur = 0;

      context.fillStyle = '#f5f3ff';
      context.font = '700 96px "Exo 2 Variable", sans-serif';
      context.fillText('CHIPTA', 64, 190);
      context.fillStyle = '#a5f3fc';
      context.font = '500 34px "Exo 2 Variable", sans-serif';
      context.fillText(labels.subtitle.toUpperCase(), 68, 250, 620);
      context.fillStyle = 'rgba(238,234,255,0.75)';
      context.font = '400 30px "Inter Variable", sans-serif';
      context.fillText(labels.seat, 68, 400, 620);
      context.fillText(labels.place, 68, 450, 620);

      // perforation
      context.setLineDash([14, 14]);
      context.strokeStyle = 'rgba(165,243,252,0.6)';
      context.lineWidth = 4;
      context.beginPath();
      context.moveTo(720, 40);
      context.lineTo(720, height - 40);
      context.stroke();
      context.setLineDash([]);

      // QR-like block (decoration)
      const cell = 18;
      for (let y = 0; y < 10; y++) {
        for (let x = 0; x < 10; x++) {
          if ((x * 7 + y * 13 + x * y) % 3 !== 0 || (x < 3 && y < 3)) {
            context.fillStyle = 'rgba(245,243,255,0.9)';
            context.fillRect(780 + x * cell, 190 + y * cell, cell - 3, cell - 3);
          }
        }
      }
    },
    ['700 96px "Exo 2 Variable"', '400 30px "Inter Variable"'],
  );
  texture.anisotropy = 4;
  return texture;
}

function roundRect(context: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number) {
  context.beginPath();
  context.moveTo(x + r, y);
  context.arcTo(x + w, y, x + w, y + h, r);
  context.arcTo(x + w, y + h, x, y + h, r);
  context.arcTo(x, y + h, x, y, r);
  context.arcTo(x, y, x + w, y, r);
  context.closePath();
}

function Rings({ animate }: { animate: boolean }) {
  const group = useRef<Group>(null);
  useFrame((_, delta) => {
    if (animate && group.current) {
      group.current.rotation.z += delta * 0.12;
      group.current.rotation.y += delta * 0.05;
    }
  });
  return (
    <group ref={group} rotation={[1.1, 0.2, 0]}>
      {[2.3, 2.75, 3.25].map((radius, index) => (
        <mesh key={radius} rotation={[0, index * 0.5, 0]}>
          <torusGeometry args={[radius, 0.012, 16, 160]} />
          <meshBasicMaterial color={index === 1 ? '#22d3ee' : '#a78bfa'} toneMapped={false} transparent opacity={0.45} />
        </mesh>
      ))}
    </group>
  );
}

const PARTICLE_COUNT = 700;

function Particles({ animate }: { animate: boolean }) {
  const points = useRef<Points>(null);
  const positions = useMemo(() => {
    const random = seededRandom(7);
    const array = new Float32Array(PARTICLE_COUNT * 3);
    for (let i = 0; i < PARTICLE_COUNT; i++) {
      const radius = 3 + random() * 6;
      const angle = random() * Math.PI * 2;
      array[i * 3] = Math.cos(angle) * radius;
      array[i * 3 + 1] = (random() - 0.5) * 6;
      array[i * 3 + 2] = Math.sin(angle) * radius - 3;
    }
    return array;
  }, []);
  useFrame((_, delta) => {
    if (animate && points.current) {
      points.current.rotation.y += delta * 0.03;
    }
  });
  return (
    <points ref={points}>
      <bufferGeometry>
        <bufferAttribute attach="attributes-position" args={[positions, 3]} />
      </bufferGeometry>
      <pointsMaterial size={0.035} color="#c4b5fd" transparent opacity={0.8} depthWrite={false} blending={AdditiveBlending} />
    </points>
  );
}

/** Soft round glow behind the ticket, drawn once into a small canvas texture. */
function Halo({ color, size }: { color: string; size: number }) {
  const texture = useMemo(
    () =>
      canvasTexture(128, 128, (context) => {
        const gradient = context.createRadialGradient(64, 64, 0, 64, 64, 64);
        const rgb = new Color(color);
        gradient.addColorStop(0, `rgba(${rgb.r * 255},${rgb.g * 255},${rgb.b * 255},0.4)`);
        gradient.addColorStop(1, 'rgba(0,0,0,0)');
        context.fillStyle = gradient;
        context.fillRect(0, 0, 128, 128);
      }),
    [color],
  );
  useDisposeOnChange(texture);
  return (
    <mesh position={[0, 0, -1.2]}>
      <planeGeometry args={[size, size * 0.7]} />
      <meshBasicMaterial map={texture} transparent depthWrite={false} blending={AdditiveBlending} />
    </mesh>
  );
}

/** Camera drifts towards the cursor; eased, so it never jumps. */
function CameraRig({ enabled }: { enabled: boolean }) {
  useFrame(({ camera, pointer }, delta) => {
    if (!enabled) {
      return;
    }
    const ease = 1 - Math.exp(-delta * 2.5);
    camera.position.x += (pointer.x * 0.8 - camera.position.x) * ease;
    camera.position.y += (pointer.y * 0.5 - camera.position.y) * ease;
    camera.lookAt(0, 0, 0);
  });
  return null;
}
