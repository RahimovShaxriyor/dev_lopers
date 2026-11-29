import type { ShaderMaterial } from 'three';

/** GLSL pieces shared by the stage shaders. */

/** Cheap value noise and fractal noise (OCTAVES is set per quality tier with a material define). */
export const NOISE = /* glsl */ `
float hash12(vec2 p) {
  vec3 p3 = fract(vec3(p.xyx) * 0.1031);
  p3 += dot(p3, p3.yzx + 33.33);
  return fract((p3.x + p3.y) * p3.z);
}
float valueNoise(vec2 p) {
  vec2 i = floor(p);
  vec2 f = fract(p);
  vec2 u = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x), mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}
float fbm(vec2 p) {
  float sum = 0.0;
  float amplitude = 0.5;
  for (int i = 0; i < OCTAVES; i++) {
    sum += amplitude * valueNoise(p);
    p = p * 2.03 + vec2(17.0, 9.0);
    amplitude *= 0.5;
  }
  return sum;
}
`;

/** Colours are given in linear space (three.js Color); this converts the result for the sRGB canvas. */
export const OUTPUT = /* glsl */ `
  #include <tonemapping_fragment>
  #include <colorspace_fragment>
`;

export const octaves = (tier: 'high' | 'low') => ({ OCTAVES: tier === 'high' ? 4 : 2 });

/** Sets a number uniform of a mounted material (per frame, through the material ref). */
export function setUniform(material: ShaderMaterial | null | undefined, name: string, value: number) {
  const uniform = material?.uniforms[name];
  if (uniform) {
    uniform.value = value;
  }
}
