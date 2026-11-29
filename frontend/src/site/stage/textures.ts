import { CanvasTexture } from 'three';

export type StagePalette = readonly [string, string, string];

/**
 * A soft white light spot (fake bloom): lens glows, laser sources and the halo of the LED wall are additive
 * sprites with this texture, tinted by the material colour. Cheaper than any post-processing.
 */
export function glowTexture(): CanvasTexture {
  const size = 128;
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = size;
  const context = canvas.getContext('2d');
  if (context) {
    const half = size / 2;
    const gradient = context.createRadialGradient(half, half, 0, half, half, half);
    gradient.addColorStop(0, 'rgba(255,255,255,1)');
    gradient.addColorStop(0.12, 'rgba(255,255,255,0.75)');
    gradient.addColorStop(0.35, 'rgba(255,255,255,0.18)');
    gradient.addColorStop(1, 'rgba(255,255,255,0)');
    context.fillStyle = gradient;
    context.fillRect(0, 0, size, size);
  }
  return new CanvasTexture(canvas);
}
