import { useFrame, useThree } from '@react-three/fiber';
import { useEffect, useMemo, useRef } from 'react';
import {
  CapsuleGeometry,
  Color,
  Float32BufferAttribute,
  InstancedBufferAttribute,
  InstancedBufferGeometry,
  SphereGeometry,
  type BufferGeometry,
  type ShaderMaterial,
} from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { seededRandom } from '../../shared/domain/random';
import { useDisposeOnChange } from '../../shared/ui/threeResources';
import { OUTPUT, setUniform } from './glsl';
import { FLOOR_Y } from './layout';
import { useShow } from './showContext';
import type { StagePalette } from './textures';

/** The crowd fills the floor from near the camera to the stage barrier. */
const NEAR_Z = 4.6;
const FAR_Z = -5.4;

/** Marks which part of the body a vertex belongs to: the vertex shader moves the arms around the shoulders. */
function withPart(geometry: BufferGeometry, part: number): BufferGeometry {
  const count = geometry.getAttribute('position').count;
  geometry.setAttribute('part', new Float32BufferAttribute(new Float32Array(count).fill(part), 1));
  return geometry;
}

/** One person, feet at 0: body, head and two arms hanging from the shoulders (x ±0.24, y 1.36). */
function personGeometry(detail: number): BufferGeometry {
  const body = new CapsuleGeometry(0.21, 0.95, 2, detail).translate(0, 0.75, 0);
  const head = new SphereGeometry(0.125, detail, Math.max(4, detail - 2)).translate(0, 1.6, 0);
  const left = new CapsuleGeometry(0.055, 0.55, 2, Math.max(4, detail - 2)).translate(-0.24, 1.36 - 0.33, 0);
  const right = left.clone().translate(0.48, 0, 0);
  const parts = [withPart(body, 0), withPart(head, 0), withPart(left, 1), withPart(right, 2)];
  const merged = mergeGeometries(parts);
  parts.forEach((part) => part.dispose());
  if (!merged) {
    throw new Error('crowd geometry');
  }
  return merged;
}

/**
 * Instanced crowd: one draw call, and all motion (bounce on the beat, sway, raised hands) is computed in the
 * vertex shader from per-person attributes. The CPU only updates a few uniforms per frame.
 */
const vertexShader = /* glsl */ `
attribute float part;
attribute vec4 aPlace;   // x, z, scale, turn
attribute vec4 aMove;    // timing offset, hands-up threshold, energy, one hand only
uniform float uBeats;
uniform float uHandsUp;
uniform float uEnergy;
varying vec3 vNormalView;
varying vec3 vViewPosition;
varying float vStageNear;
varying float vHeight;
mat2 rotate(float a) { float c = cos(a); float s = sin(a); return mat2(c, s, -s, c); }
void main() {
  vec3 p = position;
  vec3 n = normal;
  float beat = uBeats + aMove.x * 0.12;
  float bounce = pow(abs(sin(3.14159 * beat)), 2.0) * aMove.z * uEnergy;
  float raised = step(aMove.y, uHandsUp);
  if (part > 0.5) {
    float side = part < 1.5 ? -1.0 : 1.0;
    float up = raised * ((aMove.w > 0.5 && side < 0.0) ? 0.0 : 1.0);
    float hanging = 0.12 + 0.08 * sin(3.14159 * beat * 0.5 + aMove.x * 6.0);
    float overhead = 2.7 - 0.35 * bounce + 0.15 * sin(aMove.x * 9.0);
    float angle = side * mix(hanging, overhead, up);
    vec2 shoulder = vec2(side * 0.24, 1.36);
    p.xy = shoulder + rotate(angle) * (p.xy - shoulder);
    n.xy = rotate(angle) * n.xy;
  }
  float sway = sin(6.28318 * beat / 4.0 + aMove.x * 6.0) * 0.05 * aMove.z;
  p.xy = rotate(sway) * p.xy;
  p.y += bounce * 0.1;
  p *= aPlace.z;
  p.xz = rotate(aPlace.w) * p.xz;
  n.xz = rotate(aPlace.w) * n.xz;
  vec3 world = vec3(aPlace.x, ${FLOOR_Y.toFixed(1)}, aPlace.y) + p;
  vec4 viewPosition = modelViewMatrix * vec4(world, 1.0);
  vViewPosition = viewPosition.xyz;
  vNormalView = normalize(normalMatrix * n);
  vStageNear = 1.0 - smoothstep(${FAR_Z.toFixed(1)}, ${NEAR_Z.toFixed(1)}, aPlace.y); // edges must rise (GLSL)
  vHeight = p.y / aPlace.z;
  gl_Position = projectionMatrix * viewPosition;
}
`;

/**
 * People are seen from behind against the lit stage: dark silhouettes with a coloured rim light on the edges and
 * on top (shoulders, heads, raised hands), stronger close to the stage.
 */
const fragmentShader = /* glsl */ `
uniform vec3 uRim;
uniform vec3 uBase;
uniform float uPulse;
varying vec3 vNormalView;
varying vec3 vViewPosition;
varying float vStageNear;
varying float vHeight;
void main() {
  vec3 n = normalize(vNormalView);
  float edge = 1.0 - abs(dot(n, normalize(-vViewPosition)));
  float rim = pow(edge, 3.5) * (0.5 + 0.5 * max(n.y, 0.0));
  float top = smoothstep(1.2, 2.2, vHeight) * 0.35;
  float light = (rim + top) * mix(0.12, 1.0, vStageNear * vStageNear) * (0.7 + 0.5 * uPulse);
  gl_FragColor = vec4(uBase + uRim * light, 1.0);
  ${OUTPUT}
}
`;

export function Crowd({ count, palette, tier }: { count: number; palette: StagePalette; tier: 'high' | 'low' }) {
  const show = useShow();
  // portrait screens see a narrow slice of the floor: people are placed where they are visible
  const portrait = useThree((state) => state.size.width < state.size.height);
  const geometry = useMemo(() => {
    const person = personGeometry(tier === 'high' ? 8 : 5);
    const instanced = new InstancedBufferGeometry().copy(person as InstancedBufferGeometry);
    person.dispose();
    const random = seededRandom(11);
    const place = new Float32Array(count * 4);
    const move = new Float32Array(count * 4);
    for (let index = 0; index < count; index++) {
      // more people towards the stage (z), spread wider with distance like a real floor seen in perspective
      const depth = Math.pow(random(), 0.8);
      const z = NEAR_Z + (FAR_Z - NEAR_Z) * depth;
      const halfWidth = (portrait ? 1.2 : 2.6) + (NEAR_Z - z) * (portrait ? 0.32 : 0.75);
      place.set([(random() * 2 - 1) * halfWidth, z, 0.92 + random() * 0.18, (random() - 0.5) * 0.6], index * 4);
      move.set([random(), random(), 0.6 + random() * 0.6, random() < 0.35 ? 1 : 0], index * 4);
    }
    instanced.setAttribute('aPlace', new InstancedBufferAttribute(place, 4));
    instanced.setAttribute('aMove', new InstancedBufferAttribute(move, 4));
    instanced.instanceCount = count;
    return instanced;
  }, [count, tier, portrait]);
  useDisposeOnChange(geometry);
  const uniforms = useMemo(
    () => ({
      uBeats: { value: 0 },
      uHandsUp: { value: 0.2 },
      uEnergy: { value: 0.5 },
      uRim: { value: new Color() },
      uBase: { value: new Color('#020104') },
      uPulse: { value: 0 },
    }),
    [],
  );
  useEffect(() => {
    uniforms.uRim.value.set(palette[0]).lerp(new Color(palette[1]), 0.35).multiplyScalar(1.4);
  }, [palette, uniforms]);

  const material = useRef<ShaderMaterial>(null);
  const first = useRef(true);
  useFrame((_, delta) => {
    const beat = show.current.beat;
    const current = material.current?.uniforms;
    if (!current) {
      return;
    }
    setUniform(material.current, 'uBeats', beat.beats);
    setUniform(material.current, 'uPulse', beat.kick);
    // hands go up in the drop and come down slowly afterwards; energy grows through the build-up
    const handsTarget = beat.section === 'drop' ? 0.7 : beat.section === 'build' ? 0.25 + beat.build * 0.3 : 0.18;
    const energyTarget = beat.section === 'drop' ? 1 : beat.section === 'build' ? 0.6 + beat.build * 0.3 : 0.5;
    const ease = first.current ? 1 : 1 - Math.exp(-Math.min(delta, 0.1) * 2.5);
    first.current = false;
    const hands = current.uHandsUp?.value as number;
    const energy = current.uEnergy?.value as number;
    setUniform(material.current, 'uHandsUp', hands + (handsTarget - hands) * ease);
    setUniform(material.current, 'uEnergy', energy + (energyTarget - energy) * ease);
  });

  return (
    <mesh geometry={geometry} frustumCulled={false}>
      <shaderMaterial ref={material} uniforms={uniforms} vertexShader={vertexShader} fragmentShader={fragmentShader} toneMapped={false} />
    </mesh>
  );
}
