import { useFrame } from '@react-three/fiber';
import { useEffect, useMemo, useRef } from 'react';
import { AdditiveBlending, Color, type ShaderMaterial, type SpriteMaterial } from 'three';
import { useDisposeOnChange } from '../../shared/ui/threeResources';
import { NOISE, octaves, OUTPUT, setUniform } from './glsl';
import { useShow } from './showContext';
import { glowTexture, type StagePalette } from './textures';

const WALL = { width: 12.5, height: 5.6, y: 3.4, z: -10.9 };

const vertexShader = /* glsl */ `
varying vec2 vUv;
void main() {
  vUv = uv;
  gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
}
`;

/**
 * Visuals of the LED wall behind the DJ, drawn as real LED pixels (each cell lit from its centre).
 * The motif changes with the section: flowing ribbons in the groove, rising bars in the build-up, rings and rays
 * pulsing in the drop. The white flash of the show lights the whole wall.
 */
const fragmentShader = /* glsl */ `
uniform vec3 uA;
uniform vec3 uB;
uniform vec3 uC;
uniform float uBeats;
uniform float uKick;
uniform float uBuild;
uniform float uFlash;
uniform float uSection;
uniform float uPhrase;
uniform vec2 uCells;
varying vec2 vUv;
${NOISE}
vec3 groove(vec2 p) {
  float t = uBeats * 0.25;
  float wave = sin(p.x * 3.0 + t * 2.0) * 0.18 + sin(p.x * 7.0 - t * 3.0) * 0.06;
  float ribbon = exp(-30.0 * abs(p.y - wave)) + 0.6 * exp(-24.0 * abs(p.y + 0.28 - wave * 0.6));
  float glow = fbm(p * 2.0 + vec2(t * 0.6, 0.0));
  vec3 colour = mix(uA, uB, 0.5 + 0.5 * sin(p.x * 1.5 + t));
  return colour * (0.12 + glow * 0.3 + ribbon * (0.8 + 0.4 * uKick)) + uC * ribbon * 0.25;
}
vec3 build(vec2 p) {
  float columns = floor((p.x + 1.3) * 9.0);
  float h = fract(sin(columns * 12.9898) * 43758.5453);
  float level = clamp(uBuild * 1.2 + h * 0.25 - 0.1, 0.0, 1.0) * 1.1 - 0.55;
  float bar = step(p.y, level) * step(0.15, fract((p.x + 1.3) * 9.0));
  float sweep = exp(-18.0 * abs(fract(uBeats * 0.5) * 1.2 - 0.6 - p.y));
  vec3 colour = mix(uB, uA, p.y + 0.5);
  return colour * (bar * (0.5 + 0.5 * uKick) + 0.08) + uC * sweep * uBuild * 0.6;
}
vec3 drop(vec2 p) {
  float r = length(p * vec2(1.0, 1.6));
  float a = atan(p.y, p.x);
  float rings = pow(0.5 + 0.5 * sin(r * 12.0 - uBeats * 6.28318), 5.0);
  float rays = pow(0.5 + 0.5 * sin(a * (uPhrase > 0.5 ? 8.0 : 6.0) + uBeats * 0.8), 8.0) * smoothstep(0.1, 0.6, r);
  float pulse = exp(-r * 3.0) * uKick;
  vec3 colour = mix(uA, uC, 0.5 + 0.5 * sin(a * 2.0 + uBeats * 0.5));
  return colour * (0.08 + rings * 0.5 + rays * 0.5 + pulse * 1.2) + uB * pulse * 0.4;
}
void main() {
  vec2 cell = (floor(vUv * uCells) + 0.5) / uCells;
  vec2 p = (cell - 0.5) * vec2(2.2, 1.0);
  vec3 colour = uSection < 0.5 ? groove(p) : uSection < 1.5 ? build(p) : drop(p);
  colour = mix(colour, vec3(1.0), uFlash * 0.85);
  vec2 inCell = fract(vUv * uCells) - 0.5;
  float led = 1.0 - smoothstep(0.32, 0.5, length(inCell));
  gl_FragColor = vec4(colour * mix(0.35, 1.25, led), 1.0);
  ${OUTPUT}
}
`;

const SECTIONS = { groove: 0, build: 1, drop: 2 } as const;

export function LedWall({ palette, tier }: { palette: StagePalette; tier: 'high' | 'low' }) {
  const show = useShow();
  const uniforms = useMemo(
    () => ({
      uA: { value: new Color() },
      uB: { value: new Color() },
      uC: { value: new Color() },
      uBeats: { value: 0 },
      uKick: { value: 0 },
      uBuild: { value: 0 },
      uFlash: { value: 0 },
      uSection: { value: 0 },
      uPhrase: { value: 0 },
      // fewer, bigger LEDs on the light tier: small screens would turn tiny LEDs into moiré
      uCells: { value: tier === 'high' ? [150, 68] : [84, 38] },
    }),
    [tier],
  );
  const glow = useMemo(() => glowTexture(), []);
  useDisposeOnChange(glow);
  const halo = useRef<SpriteMaterial>(null);
  const haloColor = useMemo(() => new Color(), []);
  useEffect(() => {
    uniforms.uA.value.set(palette[0]);
    uniforms.uB.value.set(palette[1]);
    uniforms.uC.value.set(palette[2]);
    haloColor.set(palette[0]).lerp(new Color(palette[1]), 0.4);
  }, [palette, uniforms, haloColor]);

  const screen = useRef<ShaderMaterial>(null);
  useFrame(() => {
    const beat = show.current.beat;
    setUniform(screen.current, 'uBeats', beat.beats);
    setUniform(screen.current, 'uKick', beat.kick);
    setUniform(screen.current, 'uBuild', beat.build);
    setUniform(screen.current, 'uFlash', beat.flash);
    setUniform(screen.current, 'uSection', SECTIONS[beat.section]);
    setUniform(screen.current, 'uPhrase', beat.phrase % 2);
    if (halo.current) {
      halo.current.color.copy(haloColor).multiplyScalar(0.55 + 0.25 * beat.kick + 0.4 * beat.flash);
    }
  });

  return (
    <group position={[0, WALL.y, WALL.z]}>
      {/* frame */}
      <mesh position={[0, 0, -0.12]}>
        <boxGeometry args={[WALL.width + 0.4, WALL.height + 0.4, 0.2]} />
        <meshStandardMaterial color="#0a0810" roughness={0.5} metalness={0.6} />
      </mesh>
      <mesh>
        <planeGeometry args={[WALL.width, WALL.height]} />
        <shaderMaterial
          ref={screen}
          uniforms={uniforms}
          defines={octaves(tier)}
          vertexShader={vertexShader}
          fragmentShader={fragmentShader}
          toneMapped={false}
        />
      </mesh>
      {/* behind the frame: the light of the wall spilling around it into the haze (fake bloom) */}
      <sprite position={[0, 0, -0.4]} scale={[WALL.width * 2.2, WALL.height * 2.8, 1]}>
        <spriteMaterial ref={halo} map={glow} blending={AdditiveBlending} depthWrite={false} transparent opacity={0.85} toneMapped={false} />
      </sprite>
    </group>
  );
}
