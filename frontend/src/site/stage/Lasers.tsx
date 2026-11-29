import { useFrame } from '@react-three/fiber';
import { useEffect, useMemo, useRef } from 'react';
import { AdditiveBlending, BufferGeometry, Color, DoubleSide, Float32BufferAttribute, type Group, type ShaderMaterial, type SpriteMaterial } from 'three';
import { useDisposeOnChange } from '../../shared/ui/threeResources';
import { NOISE, octaves, OUTPUT, setUniform } from './glsl';
import { useShow } from './showContext';
import { glowTexture, type StagePalette } from './textures';

const LENGTH = 30;
/** Half of the fan opening, radians. */
const HALF_ANGLE = 0.62;

const vertexShader = /* glsl */ `
varying vec2 vLocal;
void main() {
  vLocal = position.xy;
  gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
}
`;

/**
 * A laser fan drawn in one triangle: thin lines radiating from the source, visible only where the haze is,
 * anti-aliased with screen-space derivatives so they stay crisp without MSAA.
 */
const fragmentShader = /* glsl */ `
uniform vec3 uColor;
uniform float uIntensity;
uniform float uLines;
uniform float uScan;
uniform float uTime;
varying vec2 vLocal;
${NOISE}
void main() {
  float dist = length(vLocal);
  float angle = atan(vLocal.x, vLocal.y);
  float lines = (angle / ${(HALF_ANGLE * 2).toFixed(3)} + 0.5) * uLines + uScan;
  float fromLine = abs(fract(lines) - 0.5);
  float halfWidth = (0.02 / max(dist, 0.1)) / (${(HALF_ANGLE * 2).toFixed(3)} / uLines);
  float aa = fwidth(lines);
  float width = max(halfWidth, aa * 0.8);
  float line = (1.0 - smoothstep(width * 0.5, width, 0.5 - fromLine)) * min(1.0, halfWidth / width * 1.5);
  float halo = exp(-(0.5 - fromLine) / (width * 4.0)) * 0.05;
  float fade = smoothstep(0.3, 2.0, dist) * (1.0 - smoothstep(LENGTH_FADE_START, ${LENGTH.toFixed(1)}, dist));
  float smoke = 0.35 + 0.9 * fbm(vec2(vLocal.x * 0.35, vLocal.y * 0.12 - uTime * 0.2));
  float alpha = (line + halo) * fade * smoke * uIntensity;
  gl_FragColor = vec4(uColor * alpha, 1.0);
  ${OUTPUT}
}
`.replace('LENGTH_FADE_START', (LENGTH * 0.35).toFixed(1));

function fanGeometry(): BufferGeometry {
  const reach = Math.tan(HALF_ANGLE) * LENGTH;
  const geometry = new BufferGeometry();
  geometry.setAttribute('position', new Float32BufferAttribute([0, 0, 0, reach, LENGTH, 0, -reach, LENGTH, 0], 3));
  return geometry;
}

/** Laser sources: on the LED wall top and on both stage wings. Lasers play in the drop, one fan hints in the build-up. */
interface LaserSource {
  position: [number, number, number];
  lines: number;
  yaw: number;
  tilt: number;
  scanSpeed: number;
}

const SOURCES: readonly LaserSource[] = [
  { position: [0, 6.2, -10.6], lines: 14, yaw: 0, tilt: 1.7, scanSpeed: 0.5 },
  { position: [-6.4, -0.55, -6.6], lines: 9, yaw: 0.45, tilt: 1.38, scanSpeed: -0.35 },
  { position: [6.4, -0.55, -6.6], lines: 9, yaw: -0.45, tilt: 1.38, scanSpeed: 0.35 },
];

export function Lasers({ fans, palette, tier }: { fans: number; palette: StagePalette; tier: 'high' | 'low' }) {
  const show = useShow();
  const geometry = useMemo(() => fanGeometry(), []);
  useDisposeOnChange(geometry);
  const glow = useMemo(() => glowTexture(), []);
  useDisposeOnChange(glow);
  const sources = SOURCES.slice(0, fans);
  const uniforms = useMemo(
    () =>
      SOURCES.map((source) => ({
        uColor: { value: new Color() },
        uIntensity: { value: 0 },
        uLines: { value: source.lines },
        uScan: { value: 0 },
        uTime: { value: 0 },
      })),
    [],
  );
  const color = useMemo(() => new Color(), []);
  useEffect(() => {
    // laser colour: the cool colour of the event, pushed towards a pure laser tone
    color.set(palette[1]).lerp(new Color('#ffffff'), 0.12);
    uniforms.forEach((uniform) => uniform.uColor.value.copy(color));
  }, [palette, uniforms, color]);
  const fansRef = useRef<(Group | null)[]>([]);
  const sparks = useRef<(SpriteMaterial | null)[]>([]);
  const materials = useRef<(ShaderMaterial | null)[]>([]);

  useFrame(() => {
    const beat = show.current.beat;
    const tau = Math.PI * 2;
    sources.forEach((source, index) => {
      const fan = fansRef.current[index];
      const material = materials.current[index];
      if (!fan || !material) {
        return;
      }
      let intensity = 0;
      if (beat.section === 'drop') {
        // in the second half of the drop the lasers dim between beats (once per beat, about 2 Hz)
        const gate = beat.bar >= 12 && beat.beatPhase > 0.6 ? 0.4 : 1;
        intensity = (index === 0 ? 1 : 0.7) * gate;
      } else if (beat.section === 'build' && index === 0) {
        intensity = 0.15 + 0.45 * beat.build;
      }
      setUniform(material, 'uIntensity', intensity);
      setUniform(material, 'uScan', beat.beats * source.scanSpeed * 0.25);
      setUniform(material, 'uTime', show.current.seconds);
      // the sheet tilts up and down over the crowd and turns slowly
      const tilt = source.tilt + 0.14 * Math.sin((tau * beat.beats) / 8 + index * 1.7);
      fan.rotation.set(tilt, source.yaw + 0.18 * Math.sin((tau * beat.beats) / 16 + index), 0, 'YXZ');
      fan.visible = intensity > 0.01;
      const spark = sparks.current[index];
      if (spark) {
        spark.opacity = Math.min(1, intensity);
        spark.color.copy(color);
      }
    });
  });

  return (
    <group>
      {sources.map((source, index) => (
        <group key={index} position={source.position}>
          <group
            ref={(group) => {
              fansRef.current[index] = group;
            }}
          >
            <mesh geometry={geometry} renderOrder={3} frustumCulled={false}>
              <shaderMaterial
                ref={(material) => {
                  materials.current[index] = material;
                }}
                uniforms={uniforms[index]}
                defines={octaves(tier)}
                vertexShader={vertexShader}
                fragmentShader={fragmentShader}
                transparent
                depthWrite={false}
                blending={AdditiveBlending}
                side={DoubleSide}
                toneMapped={false}
              />
            </mesh>
          </group>
          <sprite scale={[1.1, 1.1, 1]}>
            <spriteMaterial
              ref={(material) => {
                sparks.current[index] = material;
              }}
              map={glow}
              blending={AdditiveBlending}
              depthWrite={false}
              transparent
              toneMapped={false}
            />
          </sprite>
        </group>
      ))}
    </group>
  );
}
