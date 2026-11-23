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
  const shapes = Array.from({ length: 7 }, (_, index) => ({
    cx: 10 + random() * 80,
    cy: 10 + random() * 80,
    r: 8 + random() * 26,
    color: [a, b, c][index % 3],
  }));

  return (
    <svg className={className} viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id={`bg-${id}`} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor={a} />
          <stop offset="1" stopColor={b} />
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
      {shapes.map((shape, index) => (
        <circle key={index} cx={shape.cx} cy={shape.cy} r={shape.r} fill={shape.color} opacity="0.75" filter={`url(#blur-${id})`} />
      ))}
      <rect width="100" height="100" fill={`url(#fade-${id})`} />
    </svg>
  );
}
