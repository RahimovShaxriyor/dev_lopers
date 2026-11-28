import { useId } from 'react';
import { seededRandom } from '../domain/random';
import type { Palette } from '../domain/palette';

interface PosterProps {
  /** Same seed = same picture (the event id). */
  seed: number;
  palette: Palette;
  className?: string;
}

/**
 * Generated event artwork (the backend has no images yet). Decorative only: the title and the facts
 * are always shown as real text next to it.
 */
export function Poster({ seed, palette, className }: PosterProps) {
  const id = useId().replace(/:/g, '');
  const [a, b, c] = palette;
  const random = seededRandom(seed * 104_729);
  const glows = Array.from({ length: 5 }, (_, index) => ({
    cx: 12 + random() * 76,
    cy: 12 + random() * 58,
    r: 13 + random() * 23,
    color: palette[index % palette.length],
  }));
  const beams = Array.from({ length: 5 }, (_, index) => ({
    top: 10 + random() * 80,
    bottom: 8 + random() * 84,
    width: 10 + random() * 13,
    color: palette[index % palette.length],
  }));
  const crowd = Array.from({ length: 18 }, (_, index) => ({
    x: index * 6 - 2 + random() * 2,
    height: 6 + random() * 10,
    width: 2.8 + random() * 2.4,
  }));

  return (
    <svg className={className} viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id={`bg-${id}`} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#08050d" />
          <stop offset="0.48" stopColor={a} stopOpacity="0.72" />
          <stop offset="1" stopColor={b} stopOpacity="0.82" />
        </linearGradient>
        {/* a filter region bigger than the shape, otherwise the blur is cut into squares */}
        <filter id={`blur-${id}`} x="-100%" y="-100%" width="300%" height="300%">
          <feGaussianBlur stdDeviation="9" />
        </filter>
        <linearGradient id={`fade-${id}`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0.45" stopColor="#000" stopOpacity="0" />
          <stop offset="1" stopColor="#000" stopOpacity="0.55" />
        </linearGradient>
      </defs>
      <rect width="100" height="100" fill={`url(#bg-${id})`} />
      {glows.map((glow, index) => (
        <circle key={index} cx={glow.cx} cy={glow.cy} r={glow.r} fill={glow.color} opacity="0.7" filter={`url(#blur-${id})`} />
      ))}
      <rect x="13" y="34" width="74" height="39" rx="2" fill="#09070d" opacity="0.62" />
      <rect x="18" y="39" width="64" height="28" rx="1" fill={c} opacity="0.18" />
      {beams.map((beam, index) => (
        <path
          key={index}
          d={`M ${beam.top - 1} 12 L ${beam.top + 1} 12 L ${beam.bottom + beam.width} 88 L ${beam.bottom - beam.width} 88 Z`}
          fill={beam.color}
          opacity="0.24"
        />
      ))}
      <rect x="8" y="72" width="84" height="9" rx="1.5" fill="#0b0810" opacity="0.92" />
      {crowd.map((person, index) => (
        <g key={index} transform={`translate(${person.x} ${100 - person.height})`} fill="#08060c">
          <circle cx={person.width / 2} cy="0" r={person.width / 2} />
          <rect y={person.width / 2} width={person.width} height={person.height} rx={person.width / 2} />
        </g>
      ))}
      <rect width="100" height="100" fill={`url(#fade-${id})`} />
    </svg>
  );
}
