import { useState } from 'react';
import type { Palette } from '../domain/palette';
import { Poster } from './Poster';

interface EventImageProps {
  seed: number;
  palette: Palette;
  /** Main url; null = no picture. */
  src: string | null;
  /** Optional srcset / sizes for responsive variants. */
  srcSet?: string;
  sizes?: string;
  className?: string;
  /** Hero pictures load eagerly, cards lazily. */
  eager?: boolean;
}

/**
 * The event photo; the generated poster when there is none or it fails to load. Decorative: the title and the facts
 * are always real text next to it.
 */
export function EventImage({ seed, palette, src, srcSet, sizes, className, eager = false }: EventImageProps) {
  const [failed, setFailed] = useState<string | null>(null);
  if (!src || failed === src) {
    return <Poster seed={seed} palette={palette} className={className} />;
  }
  return (
    <img
      className={className}
      src={src}
      srcSet={srcSet}
      sizes={sizes}
      alt=""
      loading={eager ? 'eager' : 'lazy'}
      decoding="async"
      onError={() => setFailed(src)}
    />
  );
}
