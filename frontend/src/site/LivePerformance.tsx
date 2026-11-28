import { useFrame } from '@react-three/fiber';
import { useMemo, useRef, type ReactNode } from 'react';
import { Color, type Group, type ShaderMaterial } from 'three';

import { ShowTime, useShowTime } from './showTime';

/** One 108 BPM timeline; pausing freezes every performer without a jump on resume. */
export function ShowClock({ animate, children }: { animate: boolean; children: ReactNode }) {
  const time = useRef(0);
  useFrame((_, delta) => { if (animate) time.current += Math.min(delta, 0.05); }, -1);
  return <ShowTime.Provider value={time}>{children}</ShowTime.Provider>;
}

export function LedScreen({ palette }: { palette: readonly [string, string, string] }) {
  const time = useShowTime();
  const material = useRef<ShaderMaterial>(null);
  const uniforms = useMemo(() => ({ time: { value: 0 }, a: { value: new Color(palette[0]) }, b: { value: new Color(palette[1]) } }), [palette]);
  useFrame(() => { if (material.current?.uniforms.time) material.current.uniforms.time.value = time.current; });
  return (
    <mesh position={[0, 3.45, -2.04]}>
      <planeGeometry args={[8.75, 3.8]} />
      <shaderMaterial ref={material} uniforms={uniforms} toneMapped={false}
        vertexShader={`varying vec2 vUv; void main(){ vUv=uv; gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.0); }`}
        fragmentShader={`
          varying vec2 vUv; uniform float time; uniform vec3 a; uniform vec3 b;
          void main(){
            vec2 p=(vUv-.5)*vec2(2.3,1.0);
            float phase=time*1.8;
            float wave=sin(p.x*7.0+phase)*.12;
            float rings=pow(.5+.5*sin(length(p+vec2(0.,wave))*18.-phase*2.),6.);
            float ribbon=exp(-18.*abs(p.y-wave));
            float pixels=.8+.2*sin(vUv.y*380.);
            vec3 color=mix(a,b,.5+.5*sin(p.x*2.+time*.3));
            gl_FragColor=vec4((color*(.12+rings*.65+ribbon*.7))*pixels,1.);
          }`}
      />
    </mesh>
  );
}

function Limb({ length = 0.65 }: { length?: number }) {
  return <mesh position={[0, -length / 2, 0]} castShadow>
    <capsuleGeometry args={[0.095, length, 4, 8]} />
    <meshStandardMaterial color="#282239" roughness={0.75} />
  </mesh>;
}

export function Performer({ color }: { color: string }) {
  const time = useShowTime();
  const body = useRef<Group>(null);
  const left = useRef<Group>(null);
  const right = useRef<Group>(null);
  const head = useRef<Group>(null);
  useFrame(() => {
    const t = time.current;
    const beat = t * Math.PI * 3.6;
    if (body.current) {
      body.current.position.y = 0.04 * Math.sin(beat);
      body.current.rotation.z = Math.sin(t * 1.8) * 0.07;
    }
    if (head.current) { head.current.rotation.x = Math.sin(beat) * 0.13; head.current.rotation.y = Math.sin(t * .8) * .25; }
    // Alternate working the decks and greeting the audience, with smooth transitions.
    const greeting = Math.pow(.5 + .5 * Math.sin(t * .65), 3);
    if (left.current) { left.current.rotation.x = -1.1 + Math.sin(t * 2) * .2; left.current.rotation.z = -.35; }
    if (right.current) { right.current.rotation.z = .35 + greeting * 2.4; right.current.rotation.x = -.9 + greeting; }
  });
  return <group position={[0, -0.45, -6.1]}>
    <group ref={body}>
      {[-.18, .18].map(x => <mesh key={x} position={[x, .43, 0]} castShadow>
        <capsuleGeometry args={[.12, .65, 4, 8]} /><meshStandardMaterial color="#171321" />
      </mesh>)}
      <mesh position={[0, 1.2, 0]} castShadow>
        <capsuleGeometry args={[.29, .57, 5, 12]} /><meshStandardMaterial color="#30283f" roughness={.8} />
      </mesh>
      <group ref={head} position={[0, 1.91, 0]}>
        <mesh castShadow><sphereGeometry args={[.22, 16, 12]} /><meshStandardMaterial color="#b88c7a" roughness={.8} /></mesh>
        <mesh position={[0, .07, -.025]}><sphereGeometry args={[.225, 12, 8, 0, Math.PI * 2, 0, Math.PI / 2]} /><meshStandardMaterial color="#0b0812" /></mesh>
        <mesh rotation={[0, 0, .1]}><torusGeometry args={[.25, .035, 6, 16, Math.PI]} /><meshStandardMaterial color="#aaa1b5" metalness={.6} roughness={.3} /></mesh>
      </group>
      <group ref={left} position={[-.36, 1.49, 0]}><Limb /></group>
      <group ref={right} position={[.36, 1.49, 0]}><Limb /></group>
    </group>
    <mesh position={[0, .65, .6]} castShadow receiveShadow><boxGeometry args={[2.5, 1.3, .85]} /><meshStandardMaterial color="#11101a" metalness={.45} roughness={.4} /></mesh>
    <mesh position={[0, .72, 1.03]}><planeGeometry args={[2.2, .055]} /><meshBasicMaterial color={color} toneMapped={false} /></mesh>
    {[-.66, .66].map(x => <mesh key={x} position={[x, 1.32, .6]} rotation={[-Math.PI/2, 0, 0]}><torusGeometry args={[.24, .025, 6, 24]} /><meshBasicMaterial color={color} /></mesh>)}
    <pointLight position={[0, 2.5, 2]} color="#e9dfff" intensity={12} distance={6} />
  </group>;
}
