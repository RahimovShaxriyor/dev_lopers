import { useFrame, useThree } from '@react-three/fiber';
import { useEffect, useMemo, useRef } from 'react';
import { BufferGeometry, Color, Float32BufferAttribute, type ShaderMaterial } from 'three';
import { seededRandom } from '../../shared/domain/random';
import { useDisposeOnChange } from '../../shared/ui/threeResources';
import { OUTPUT, setUniform } from './glsl';
import { FLOOR_Y, STAGE_TOP } from './layout';
import { useShow } from './showContext';
import type { StagePalette } from './textures';

/** Seconds a confetti burst lives: launched with the drop (≈ 15.5 s long), it is gone before the next phrase. */
const LIFETIME = 15;

const vertexShader = /* glsl */ `
attribute vec4 aSeed;
attribute float aColour;
uniform float uSince;
uniform float uPixelRatio;
uniform vec3 uColours[4];
varying vec3 vColour;
varying float vShine;
void main() {
  float t = uSince - aSeed.w * 0.25;               // the cannons fire in a short volley
  if (t < 0.0 || t > ${LIFETIME.toFixed(1)}) {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);        // outside the screen
    gl_PointSize = 0.0;
    return;
  }
  float side = aSeed.x < 0.5 ? -1.0 : 1.0;
  vec3 start = vec3(side * 6.5, ${(STAGE_TOP + 0.4).toFixed(2)}, -6.8);
  // shot up and towards the middle of the crowd, then slowed by the air and fluttering down
  vec3 velocity = vec3(-side * (2.0 + aSeed.y * 5.5), 11.0 + aSeed.z * 5.0, 3.0 + aSeed.y * 7.0);
  float drag = 1.6;
  vec3 p = start + velocity * (1.0 - exp(-drag * t)) / drag;
  p.y -= 0.75 * t;
  p.x += sin(t * (2.0 + aSeed.z * 2.0) + aSeed.y * 30.0) * 0.35 * smoothstep(0.5, 2.0, t);
  vec4 viewPosition = modelViewMatrix * vec4(p, 1.0);
  gl_Position = projectionMatrix * viewPosition;
  // pieces that reached the floor or the end of their life shrink away instead of vanishing at once
  float fade = smoothstep(${FLOOR_Y.toFixed(1)}, ${(FLOOR_Y + 0.6).toFixed(1)}, p.y) * (1.0 - smoothstep(${(LIFETIME - 2).toFixed(1)}, ${LIFETIME.toFixed(1)}, t));
  gl_PointSize = uPixelRatio * 70.0 / -viewPosition.z * fade;
  vColour = uColours[int(aColour)];
  vShine = 0.35 + 0.65 * abs(sin(t * (5.0 + aSeed.z * 6.0) + aSeed.x * 20.0));   // paper turning in the light
}
`;

const fragmentShader = /* glsl */ `
varying vec3 vColour;
varying float vShine;
void main() {
  vec2 c = gl_PointCoord - 0.5;
  // a thin paper strip, not a round dot
  if (abs(c.x) > 0.5 * vShine || abs(c.y) > 0.22) discard;
  gl_FragColor = vec4(vColour * (0.4 + vShine * 0.9), 1.0);
  ${OUTPUT}
}
`;

/** Confetti cannons on both sides of the stage fire when the drop starts. */
export function Confetti({ count, palette }: { count: number; palette: StagePalette }) {
  const show = useShow();
  const pixelRatio = useThree((state) => state.viewport.dpr);
  const geometry = useMemo(() => {
    const random = seededRandom(23);
    const seeds = new Float32Array(count * 4);
    const colours = new Float32Array(count);
    for (let index = 0; index < count; index++) {
      seeds.set([random(), random(), random(), random()], index * 4);
      colours[index] = Math.floor(random() * 4);
    }
    const points = new BufferGeometry();
    points.setAttribute('position', new Float32BufferAttribute(new Float32Array(count * 3), 3));
    points.setAttribute('aSeed', new Float32BufferAttribute(seeds, 4));
    points.setAttribute('aColour', new Float32BufferAttribute(colours, 1));
    return points;
  }, [count]);
  useDisposeOnChange(geometry);
  const uniforms = useMemo(
    () => ({
      uSince: { value: 1000 },
      uPixelRatio: { value: 1 },
      uColours: { value: [new Color(), new Color(), new Color(), new Color('#fff4d6')] },
    }),
    [],
  );
  useEffect(() => {
    palette.forEach((colour, index) => uniforms.uColours.value[index]?.set(colour));
  }, [palette, uniforms]);
  const material = useRef<ShaderMaterial>(null);
  useFrame(() => {
    const since = show.current.beat.sinceDrop;
    setUniform(material.current, 'uSince', Number.isFinite(since) ? since : 1000);
    setUniform(material.current, 'uPixelRatio', pixelRatio);
  });

  return (
    <points geometry={geometry} frustumCulled={false}>
      <shaderMaterial ref={material} uniforms={uniforms} vertexShader={vertexShader} fragmentShader={fragmentShader} toneMapped={false} />
    </points>
  );
}
