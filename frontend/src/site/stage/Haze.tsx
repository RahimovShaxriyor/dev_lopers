import { useFrame } from '@react-three/fiber';
import { useEffect, useMemo, useRef } from 'react';
import { AdditiveBlending, Color, type ShaderMaterial } from 'three';
import { NOISE, octaves, OUTPUT, setUniform } from './glsl';
import { useShow } from './showContext';
import type { StagePalette } from './textures';

const vertexShader = /* glsl */ `
varying vec2 vUv;
void main() {
  vUv = uv;
  gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
}
`;

/**
 * One layer of stage haze: drifting smoke lit from the stage. Brighter high up near the rig and in the middle,
 * tinted by the event colours, breathing a little with the kick. Several layers at different depths give volume.
 */
const fragmentShader = /* glsl */ `
uniform vec3 uTint;
uniform vec3 uWarm;
uniform float uTime;
uniform float uSeed;
uniform float uStrength;
uniform float uKick;
varying vec2 vUv;
${NOISE}
void main() {
  vec2 p = vUv * vec2(3.2, 1.4) + vec2(uSeed);
  float smoke = fbm(p + vec2(uTime * 0.035, uTime * 0.012));
  smoke = smoothstep(0.25, 0.85, fbm(p * 1.7 + smoke * 1.3 - vec2(uTime * 0.02, 0.0)));
  float rig = exp(-pow((vUv.y - 0.78) * 2.6, 2.0)) * 0.8 + 0.25;
  float centre = exp(-pow((vUv.x - 0.5) * 2.4, 2.0)) * 0.7 + 0.3;
  float edges = smoothstep(0.0, 0.18, vUv.x) * (1.0 - smoothstep(0.82, 1.0, vUv.x)) * smoothstep(0.0, 0.25, vUv.y) * (1.0 - smoothstep(0.85, 1.0, vUv.y));
  vec3 colour = mix(uTint, uWarm, smoothstep(0.3, 0.9, vUv.x + smoke * 0.3));
  float alpha = smoke * rig * centre * edges * uStrength * (0.85 + 0.25 * uKick);
  gl_FragColor = vec4(colour * alpha, 1.0);
  ${OUTPUT}
}
`;

const LAYERS = [
  { z: -9.5, y: 4.2, width: 30, height: 13, strength: 0.15 },
  { z: -4.5, y: 3.6, width: 34, height: 13, strength: 0.1 },
  { z: -7, y: 5.4, width: 28, height: 9, strength: 0.12 },
  { z: 0, y: 4.8, width: 38, height: 10, strength: 0.06 },
];

export function Haze({ layers, palette, tier }: { layers: number; palette: StagePalette; tier: 'high' | 'low' }) {
  const show = useShow();
  const uniforms = useMemo(
    () =>
      LAYERS.map((layer, index) => ({
        uTint: { value: new Color() },
        uWarm: { value: new Color() },
        uTime: { value: 0 },
        uSeed: { value: index * 3.7 },
        uStrength: { value: layer.strength * (tier === 'low' ? 1.35 : 1) },
        uKick: { value: 0 },
      })),
    [tier],
  );
  useEffect(() => {
    const lavender = new Color('#b9a8e6');
    uniforms.forEach((uniform) => {
      uniform.uTint.value.set(palette[0]).lerp(lavender, 0.55);
      uniform.uWarm.value.set(palette[1]).lerp(lavender, 0.5);
    });
  }, [palette, uniforms]);

  const materials = useRef<(ShaderMaterial | null)[]>([]);
  useFrame(() => {
    const { seconds, beat } = show.current;
    for (const material of materials.current) {
      setUniform(material, 'uTime', seconds);
      setUniform(material, 'uKick', beat.kick * (beat.section === 'drop' ? 1 : 0.4));
    }
  });

  return (
    <group>
      {LAYERS.slice(0, layers).map((layer, index) => (
        <mesh key={index} position={[0, layer.y, layer.z]} renderOrder={1}>
          <planeGeometry args={[layer.width, layer.height]} />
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
            toneMapped={false}
          />
        </mesh>
      ))}
    </group>
  );
}
