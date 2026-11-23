import { ContactShadows, Float, RoundedBox } from '@react-three/drei';
import { Canvas, useFrame, useThree } from '@react-three/fiber';
import { useMemo, useRef } from 'react';
import { CanvasTexture, SRGBColorSpace, type Group } from 'three';
import type { SceneProps } from '../../shared/ui/Scene3D';
import { canvasTexture, useDisposeOnChange } from '../../shared/ui/threeResources';

const TICKETS = [
  { title: 'Silk Road Symphony', row: 'C', seat: 7, accent: '#c8a46b', position: [-0.95, -0.1, -0.4], rotation: [0.05, 0.35, 0.22] },
  { title: 'The Last Caravan', row: 'A', seat: 3, accent: '#9f7aea', position: [0, 0.12, 0], rotation: [0.02, 0.05, -0.02] },
  { title: 'Jazz on the Roof', row: 'E', seat: 11, accent: '#d97757', position: [0.95, -0.05, -0.35], rotation: [0.05, -0.32, -0.2] },
] as const;

/** Texts printed on the tickets, in the page language. */
export interface LuxuryTicketLabels {
  /** "Row {row}, seat {number}" from the dictionary, still with the placeholders. */
  seatTemplate: (row: string, seat: number) => string;
  demo: string;
}

/**
 * Luxury hero: three paper tickets fanned out on a soft shadow. The fan tilts towards the cursor with a
 * damped spring, which feels like a physical object rather than an animation.
 */
export default function LuxuryScene({ animate, labels }: SceneProps & { labels: LuxuryTicketLabels }) {
  return (
    <Canvas
      dpr={[1, 1.75]}
      camera={{ position: [0, 0.3, 6.8], fov: 35 }}
      // no tone mapping: paper stays paper-white instead of turning grey
      flat
      frameloop={animate ? 'always' : 'demand'}
      gl={{ antialias: true, alpha: true }}
      eventSource={document.body}
      eventPrefix="client"
      aria-hidden="true"
    >
      <ambientLight intensity={1.1} />
      <directionalLight position={[3, 5, 4]} intensity={1.6} />
      <directionalLight position={[-4, 2, 2]} intensity={0.6} color="#fde7c8" />
      <TiltingFan animate={animate} labels={labels} />
      <ContactShadows position={[0, -1.45, 0]} opacity={0.35} scale={9} blur={2.6} far={3} frames={animate ? Infinity : 1} />
    </Canvas>
  );
}

function TiltingFan({ animate, labels }: { animate: boolean; labels: LuxuryTicketLabels }) {
  const group = useRef<Group>(null);
  const { pointer } = useThree();
  const velocity = useRef({ x: 0, y: 0 });

  useFrame((_, delta) => {
    const fan = group.current;
    if (!animate || !fan) {
      return;
    }
    // damped spring towards the cursor
    const step = Math.min(delta, 1 / 30);
    const targetY = pointer.x * 0.35;
    const targetX = -pointer.y * 0.2;
    velocity.current.y += (targetY - fan.rotation.y) * 18 * step;
    velocity.current.x += (targetX - fan.rotation.x) * 18 * step;
    velocity.current.y *= 1 - 7 * step;
    velocity.current.x *= 1 - 7 * step;
    fan.rotation.y += velocity.current.y * step * 4;
    fan.rotation.x += velocity.current.x * step * 4;
  });

  return (
    <group ref={group}>
      {TICKETS.map((ticket, index) => (
        <Float key={ticket.title} enabled={animate} speed={1.1 + index * 0.2} rotationIntensity={0.15} floatIntensity={0.35}>
          <PaperTicket
            title={ticket.title}
            seat={labels.seatTemplate(ticket.row, ticket.seat)}
            demo={labels.demo}
            accent={ticket.accent}
            position={ticket.position}
            rotation={ticket.rotation}
          />
        </Float>
      ))}
    </group>
  );
}

interface PaperTicketProps {
  title: string;
  seat: string;
  demo: string;
  accent: string;
  position: readonly [number, number, number];
  rotation: readonly [number, number, number];
}

function PaperTicket({ title, seat, demo, accent, position, rotation }: PaperTicketProps) {
  const face = useMemo(() => paperFace(title, seat, demo, accent), [title, seat, demo, accent]);
  useDisposeOnChange(face);
  return (
    <group position={position as [number, number, number]} rotation={rotation as [number, number, number]}>
      <RoundedBox args={[1.5, 2.4, 0.03]} radius={0.06} smoothness={4}>
        <meshStandardMaterial color="#efe8de" roughness={0.85} />
      </RoundedBox>
      <mesh position={[0, 0, 0.017]}>
        <planeGeometry args={[1.42, 2.32]} />
        {/* printed face is not darkened by the lights: it stays as bright as real paper */}
        <meshBasicMaterial map={face} />
      </mesh>
    </group>
  );
}

/** Ticket face: serif title, gold band, thin lines - like letterpress on thick paper. */
function paperFace(title: string, seat: string, demo: string, accent: string): CanvasTexture {
  const width = 600;
  const height = 980;
  const texture = canvasTexture(
    width,
    height,
    (context) => {
      context.fillStyle = '#fbf8f3';
      context.fillRect(0, 0, width, height);
      context.fillStyle = accent;
      context.fillRect(0, 0, width, 150);
      context.fillStyle = '#fbf8f3';
      context.font = '600 44px "Cormorant Variable", serif';
      context.fillText('CHIPTA', 44, 96);

      context.fillStyle = '#1c1917';
      context.font = '500 64px "Cormorant Variable", serif';
      wrap(context, title, 44, 290, width - 88, 70);

      context.strokeStyle = 'rgba(28,25,23,0.25)';
      context.lineWidth = 2;
      for (const y of [520, 640]) {
        context.beginPath();
        context.moveTo(44, y);
        context.lineTo(width - 44, y);
        context.stroke();
      }
      context.fillStyle = 'rgba(28,25,23,0.7)';
      context.font = '400 34px "Inter Variable", sans-serif';
      context.fillText(seat, 44, 600, width - 88);

      context.setLineDash([10, 12]);
      context.beginPath();
      context.moveTo(0, 820);
      context.lineTo(width, 820);
      context.stroke();
      context.setLineDash([]);
      context.fillStyle = accent;
      context.font = 'italic 500 40px "Cormorant Variable", serif';
      context.fillText(demo, 44, 905);
    },
    ['500 64px "Cormorant Variable"', '400 34px "Inter Variable"'],
  );
  texture.colorSpace = SRGBColorSpace;
  texture.anisotropy = 4;
  return texture;
}

function wrap(context: CanvasRenderingContext2D, text: string, x: number, y: number, maxWidth: number, lineHeight: number) {
  let line = '';
  let lineY = y;
  for (const word of text.split(' ')) {
    const test = line ? `${line} ${word}` : word;
    if (context.measureText(test).width > maxWidth && line) {
      context.fillText(line, x, lineY);
      line = word;
      lineY += lineHeight;
    } else {
      line = test;
    }
  }
  context.fillText(line, x, lineY);
}
