import { useFrame, useThree } from '@react-three/fiber';
import { useEffect, useMemo, useRef } from 'react';
import { AdditiveBlending, Color, ConeGeometry, DoubleSide, type Group, type ShaderMaterial, type SpriteMaterial } from 'three';
import { useDisposeOnChange } from '../../shared/ui/threeResources';
import { aimFixture, type Fixture } from './choreography';
import { NOISE, octaves, OUTPUT } from './glsl';
import { TRUSS_Y, TRUSS_Z } from './layout';
import { useShow } from './showContext';
import { glowTexture, type StagePalette } from './textures';

const BEAM_LENGTH = 17;
const BEAM_RADIUS = 2.1;
/** Half of the truss width covered by fixtures; portrait screens see only the middle, so the lamps move closer. */
const SPAN = 7.2;
const PORTRAIT_SPAN = 3.6;

const vertexShader = /* glsl */ `
varying vec2 vUv;
varying vec3 vNormalView;
varying vec3 vViewPosition;
void main() {
  vUv = uv;
  vec4 viewPosition = modelViewMatrix * vec4(position, 1.0);
  vViewPosition = viewPosition.xyz;
  vNormalView = normalize(normalMatrix * normal);
  gl_Position = projectionMatrix * viewPosition;
}
`;

/**
 * A light beam in haze: brightest along the axis (seen through more lit haze), soft at the edges, fading with
 * distance, broken up by drifting smoke. Additive, so crossing beams add up like real light.
 */
const fragmentShader = /* glsl */ `
uniform vec3 uColor;
uniform float uIntensity;
uniform float uTime;
varying vec2 vUv;
varying vec3 vNormalView;
varying vec3 vViewPosition;
${NOISE}
void main() {
  float along = 1.0 - vUv.y;                     // 0 at the lamp, 1 at the end of the beam
  float facing = abs(dot(normalize(vNormalView), normalize(-vViewPosition)));
  float core = pow(facing, 2.2);
  float falloff = pow(1.0 - along, 1.6) * smoothstep(0.0, 0.04, along);
  float smoke = fbm(vec2(vUv.x * 7.0, along * 4.0 - uTime * 0.25));
  float alpha = uIntensity * core * falloff * (0.45 + 0.75 * smoke);
  gl_FragColor = vec4(uColor * alpha, 1.0);
  ${OUTPUT}
}
`;

/** Moving heads on the front truss. Each is a group (the lamp) rotated by pan and tilt, with a beam and a lens glow. */
export function MovingHeads({ count, palette, tier, animate }: { count: number; palette: StagePalette; tier: 'high' | 'low'; animate: boolean }) {
  const show = useShow();
  const span = useThree((state) => (state.size.width < state.size.height ? PORTRAIT_SPAN : SPAN));
  const geometry = useMemo(() => {
    const cone = new ConeGeometry(BEAM_RADIUS, BEAM_LENGTH, tier === 'high' ? 40 : 20, 1, true);
    cone.translate(0, -BEAM_LENGTH / 2, 0); // the tip is the lamp
    return cone;
  }, [tier]);
  useDisposeOnChange(geometry);
  const glow = useMemo(() => glowTexture(), []);
  useDisposeOnChange(glow);
  const lamps = useRef<(Group | null)[]>([]);
  const beams = useRef<(ShaderMaterial | null)[]>([]);
  const lenses = useRef<(SpriteMaterial | null)[]>([]);
  const uniforms = useMemo(
    () => Array.from({ length: count }, () => ({ uColor: { value: new Color() }, uIntensity: { value: 0 }, uTime: { value: 0 } })),
    [count],
  );
  const first = useRef(true);
  useEffect(() => {
    first.current = true;
  }, [animate]);

  useFrame((_, delta) => {
    const beat = show.current.beat;
    // moving heads have motors: they follow the pattern quickly but never jump (the lamp rotation is the state)
    const follow = first.current ? 1 : 1 - Math.exp(-Math.min(delta, 0.1) * 9);
    first.current = false;
    for (let index = 0; index < count; index++) {
      const lamp = lamps.current[index];
      const beam = beams.current[index]?.uniforms;
      if (!lamp || !beam) {
        continue;
      }
      aimFixture(index, count, beat, TARGET);
      const pan = lamp.rotation.z + (TARGET.pan - lamp.rotation.z) * follow;
      const tilt = -lamp.rotation.x + (TARGET.tilt + lamp.rotation.x) * follow;
      lamp.rotation.set(-tilt, 0, pan, 'ZXY');
      // the colour changes with every phrase, like a lighting operator would
      COLOR.set(palette[(index + beat.phrase) % palette.length] ?? palette[0]).lerp(WHITE, 0.1);
      beam.uColor?.value.copy(COLOR);
      if (beam.uIntensity && beam.uTime) {
        beam.uIntensity.value = TARGET.intensity + beat.flash * 0.25;
        beam.uTime.value = show.current.seconds;
      }
      const lens = lenses.current[index];
      if (lens) {
        lens.color.copy(COLOR).lerp(WHITE, 0.5);
        lens.opacity = Math.min(1, 0.55 + 0.45 * TARGET.intensity);
      }
    }
  });

  const step = count > 1 ? (span * 2) / (count - 1) : 0;
  return (
    <group position={[0, TRUSS_Y - 0.35, TRUSS_Z]}>
      {uniforms.map((uniform, index) => (
        <group key={index} position={[-span + index * step, 0, 0]}>
          {/* yoke and head */}
          <mesh position={[0, 0.25, 0]}>
            <boxGeometry args={[0.5, 0.18, 0.4]} />
            <meshStandardMaterial color="#17141d" roughness={0.4} metalness={0.7} />
          </mesh>
          <group
            ref={(group) => {
              lamps.current[index] = group;
            }}
          >
            <mesh position={[0, 0.02, 0]}>
              <cylinderGeometry args={[0.2, 0.26, 0.42, 14]} />
              <meshStandardMaterial color="#0f0d13" roughness={0.35} metalness={0.8} />
            </mesh>
            <sprite position={[0, -0.22, 0]} scale={[1.5, 1.5, 1]}>
              <spriteMaterial
                ref={(material) => {
                  lenses.current[index] = material;
                }}
                map={glow}
                blending={AdditiveBlending}
                depthWrite={false}
                transparent
                toneMapped={false}
              />
            </sprite>
            <mesh geometry={geometry} renderOrder={2}>
              <shaderMaterial
                ref={(material) => {
                  beams.current[index] = material;
                }}
                uniforms={uniform}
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
        </group>
      ))}
    </group>
  );
}

const WHITE = new Color('#ffffff');
/** Scratch values reused every frame (no allocation in the render loop). */
const TARGET: Fixture = { pan: 0, tilt: 0, intensity: 0 };
const COLOR = new Color();
