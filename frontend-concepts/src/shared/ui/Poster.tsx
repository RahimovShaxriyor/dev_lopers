import { useId } from 'react';
import { seededRandom } from '../domain/random';
import type { DemoEvent } from '../types';

export type PosterStyle = 'neon' | 'paper' | 'cinema';

interface PosterProps {
  event: DemoEvent;
  variant: PosterStyle;
  className?: string;
}

/**
 * Generated event artwork (no photos, works offline). The same event always gets the same picture.
 * Decorative only: the title and facts are always shown as real text next to it.
 */
export function Poster({ event, variant, className }: PosterProps) {
  const id = useId().replace(/:/g, '');
  const [a, b, c] = event.palette;
  const random = seededRandom(event.id * 104_729);
  const shapes = Array.from({ length: 7 }, (_, index) => ({
    cx: 10 + random() * 80,
    cy: 10 + random() * 80,
    r: 8 + random() * 26,
    color: [a, b, c][index % 3],
  }));
  const lines = Array.from({ length: 9 }, (_, index) => 8 + index * 10 + random() * 4);

  return (
    <svg className={className} viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id={`bg-${id}`} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor={variant === 'paper' ? '#f6f1ea' : a} />
          <stop offset="1" stopColor={variant === 'paper' ? '#e9e1d6' : variant === 'neon' ? '#07060f' : b} />
        </linearGradient>
        {/* a filter region bigger than the shape, otherwise the blur is cut into squares */}
        <filter id={`blur-${id}`} x="-100%" y="-100%" width="300%" height="300%">
          <feGaussianBlur stdDeviation={variant === 'cinema' ? 9 : 6} />
        </filter>
        <linearGradient id={`fade-${id}`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0.45" stopColor="#000" stopOpacity="0" />
          <stop offset="1" stopColor="#000" stopOpacity="0.55" />
        </linearGradient>
      </defs>
      <rect width="100" height="100" fill={`url(#bg-${id})`} />
      {variant === 'neon' && (
        <g opacity="0.9">
          {lines.map((y) => (
            <line key={y} x1="0" x2="100" y1={y} y2={y} stroke={c} strokeOpacity="0.18" strokeWidth="0.3" />
          ))}
          {shapes.slice(0, 3).map((shape, index) => (
            <circle key={index} cx={shape.cx} cy={shape.cy} r={shape.r} fill="none" stroke={shape.color} strokeWidth="0.8" />
          ))}
          <circle cx={shapes[0]?.cx} cy={shapes[0]?.cy} r="20" fill={b} opacity="0.35" filter={`url(#blur-${id})`} />
        </g>
      )}
      {variant === 'paper' && (
        <g>
          {shapes.slice(0, 2).map((shape, index) => (
            <circle key={index} cx={shape.cx} cy={shape.cy} r={shape.r} fill={shape.color} opacity={index === 0 ? 0.9 : 0.55} />
          ))}
          <rect x="14" y="62" width="72" height="0.6" fill="#1c1917" opacity="0.5" />
        </g>
      )}
      {variant === 'cinema' && (
        <g>
          {shapes.map((shape, index) => (
            <circle key={index} cx={shape.cx} cy={shape.cy} r={shape.r} fill={shape.color} opacity="0.75" filter={`url(#blur-${id})`} />
          ))}
          <rect width="100" height="100" fill={`url(#fade-${id})`} />
        </g>
      )}
    </svg>
  );
}
