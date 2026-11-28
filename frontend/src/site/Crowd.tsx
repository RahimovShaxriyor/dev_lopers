import { useFrame } from '@react-three/fiber';
import { useLayoutEffect, useMemo, useRef } from 'react';
import { Color, Object3D, Quaternion, Vector2, Vector3, type InstancedMesh } from 'three';
import { seededRandom } from '../shared/domain/random';
import { audienceMotion, useShowTime } from './showTime';

const PARTS = { torso: 1, trousers: 4, shoes: 2, skin: 4, sleeves: 2, forearms: 2, hands: 2, hair: 1, hairBack: 1 } as const;
type Part = keyof typeof PARTS;
const SHIRTS = ['#42556c', '#655568', '#9a948a', '#394a45', '#725048', '#37343f'];
const SKIN = ['#c79d80', '#a8795a', '#82543e', '#deb999', '#624432'];
const HAIR = ['#211913', '#493323', '#806046', '#a18b64', '#30272b'];
const UP = new Vector3(0, 1, 0);

/** Anatomical silhouettes, viewed from behind: shared instanced parts keep the crowd inexpensive. */
export function Crowd({ count }: { count: number }) {
  const time = useShowTime();
  const meshes = useRef<Partial<Record<Part, InstancedMesh>>>({});
  const people = useMemo(() => {
    const random = seededRandom(11);
    const columns = count > 100 ? 26 : 16;
    return Array.from({ length: count }, (_, index) => ({
      x: ((index % columns) - (columns - 1) / 2) * (18 / columns) + (random() - .5) * .18,
      z: 1.5 - Math.floor(index / columns) * .63 + (random() - .5) * .16,
      scale: .88 + random() * .22,
      width: .88 + random() * .24,
      phase: random() * Math.PI * 2,
      yaw: (random() - .5) * .3,
      gesture: index % 5,
      shirt: SHIRTS[index % SHIRTS.length] ?? '#42556c',
      skin: SKIN[index % SKIN.length] ?? '#a8795a',
      hair: HAIR[index % HAIR.length] ?? '#211913',
      longHair: index % 4 === 0,
    }));
  }, [count]);
  const scratch = useMemo(() => ({ root: new Object3D(), part: new Object3D(),
    start: new Vector3(), end: new Vector3(), direction: new Vector3(), rotation: new Quaternion() }), []);
  const torsoProfile = useMemo(() => [
    new Vector2(0, -.32), new Vector2(.33, -.32), new Vector2(.37, -.12),
    new Vector2(.46, .17), new Vector2(.5, .22), new Vector2(.41, .28),
    new Vector2(.18, .32), new Vector2(0, .32),
  ], []);

  useLayoutEffect(() => {
    for (const [name, multiplier] of Object.entries(PARTS) as [Part, number][]) {
      const mesh = meshes.current[name];
      if (!mesh) continue;
      people.forEach((person, index) => {
        const color = new Color(name === 'torso' || name === 'sleeves' ? person.shirt
          : name === 'hair' || name === 'hairBack' ? person.hair
          : name === 'trousers' ? (index % 2 ? '#263044' : '#333135')
          : name === 'shoes' ? '#18171b' : person.skin);
        for (let part = 0; part < multiplier; part++) mesh.setColorAt(index * multiplier + part, color);
      });
      if (mesh.instanceColor) mesh.instanceColor.needsUpdate = true;
    }
  }, [people]);

  useFrame(() => {
    const { root, part, start, end, direction, rotation } = scratch;
    const place = (name: Part, index: number, x: number, y: number, z: number, sx: number, sy: number, sz: number) => {
      part.position.set(x, y, z);
      part.quaternion.identity();
      part.scale.set(sx, sy, sz);
      part.updateMatrix();
      part.matrix.premultiply(root.matrix);
      meshes.current[name]?.setMatrixAt(index, part.matrix);
    };
    const segment = (name: Part, index: number, ax: number, ay: number, az: number, bx: number, by: number, bz: number, width: number) => {
      start.set(ax, ay, az); end.set(bx, by, bz);
      direction.subVectors(end, start);
      const length = direction.length();
      rotation.setFromUnitVectors(UP, direction.normalize());
      part.position.addVectors(start, end).multiplyScalar(.5);
      part.quaternion.copy(rotation);
      part.scale.set(width, length + width * .45, width);
      part.updateMatrix(); part.matrix.premultiply(root.matrix);
      meshes.current[name]?.setMatrixAt(index, part.matrix);
    };
    people.forEach((person, index) => {
      const rhythm = audienceMotion(time.current + Math.sin(person.phase) * .06);
      const bounce = rhythm.bounce * (person.gesture === 0 ? .11 : .025);
      const sway = rhythm.sway * .055;
      root.position.set(person.x, -2.02 + bounce, person.z);
      root.rotation.set(0, person.yaw, -sway);
      root.scale.set(person.scale * person.width, person.scale, person.scale);
      root.updateMatrix();
      place('torso', index, 0, 1.17, 0, .49, 1, .29);
      // Head ≈ 1/7 of body height, with a short neck and visible ears.
      place('skin', index * 4, 0, 1.63, 0, .225, .275, .235);
      place('skin', index * 4 + 1, 0, 1.45, 0, .13, .16, .13);
      place('skin', index * 4 + 2, -.119, 1.63, 0, .045, .08, .055);
      place('skin', index * 4 + 3, .119, 1.63, 0, .045, .08, .055);
      place('hair', index, 0, 1.65, .01, .235, .265, .245);
      place('hairBack', index, 0, 1.49, .085, person.longHair ? .25 : .18, person.longHair ? .36 : .18, .15);
      for (let side = 0; side < 2; side++) {
        const sign = side === 0 ? -1 : 1;
        const hip = sign * .115;
        const knee = hip + sign * .025;
        const ankle = hip + sign * .045;
        segment('trousers', index * 4 + side * 2, hip, .9, 0, knee, .48, .015, .18);
        segment('trousers', index * 4 + side * 2 + 1, knee, .48, .015, ankle, .09, 0, .14);
        place('shoes', index * 2 + side, ankle, .065, -.055, .17, .12, .29);
        const shoulderX = sign * .225;
        const raised = person.gesture === 1 || (person.gesture === 2 && side === 1);
        const wave = Math.sin(time.current * 1.8 + person.phase + side) * .08;
        const elbowX = sign * (raised ? .43 : .3);
        const elbowY = raised ? 1.58 + wave : 1.08;
        const handX = sign * (raised ? .34 + wave : .24);
        const handY = raised ? 1.91 + wave : .83 + wave * .3;
        const elbowZ = raised ? -.025 : -.08;
        const handZ = raised ? -.08 : -.17;
        segment('sleeves', index * 2 + side, shoulderX, 1.37, 0, elbowX, elbowY, elbowZ, .135);
        segment('forearms', index * 2 + side, elbowX, elbowY, elbowZ, handX, handY, handZ, .09);
        place('hands', index * 2 + side, handX, handY, handZ, .095, .14, .065);
      }
    });
    for (const mesh of Object.values(meshes.current)) mesh.instanceMatrix.needsUpdate = true;
  });

  return <group>
    {(Object.entries(PARTS) as [Part, number][]).map(([name, multiplier]) => (
      <instancedMesh key={name} ref={mesh => { if (mesh) meshes.current[name] = mesh; else delete meshes.current[name]; }}
        args={[undefined, undefined, count * multiplier]} frustumCulled={false}>
        {name === 'torso' ? <latheGeometry args={[torsoProfile, 12]} />
          : name === 'hair' ? <sphereGeometry args={[.5, 12, 8, 0, Math.PI * 2, 0, Math.PI * .6]} />
          : <sphereGeometry args={[.5, 10, 8]} />}
        <meshStandardMaterial color="#ffffff" roughness={.85} />
      </instancedMesh>
    ))}
  </group>;
}
