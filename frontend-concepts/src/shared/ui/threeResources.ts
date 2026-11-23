import { useEffect } from 'react';
import { CanvasTexture } from 'three';

/** Frees GPU memory of a texture/geometry when it is replaced or the scene goes away. */
export function useDisposeOnChange(resource: { dispose: () => void }) {
  useEffect(() => () => resource.dispose(), [resource]);
}

/**
 * A texture drawn on a canvas with web fonts. It is drawn right away and drawn again once the fonts have
 * loaded, so a fallback font is never baked into the texture.
 */
export function canvasTexture(
  width: number,
  height: number,
  draw: (context: CanvasRenderingContext2D) => void,
  fonts: readonly string[] = [],
): CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const texture = new CanvasTexture(canvas);
  const paint = () => {
    const context = canvas.getContext('2d');
    if (context) {
      context.clearRect(0, 0, width, height);
      draw(context);
      texture.needsUpdate = true;
    }
  };
  paint();
  if (fonts.length > 0 && 'fonts' in document) {
    Promise.all(fonts.map((font) => document.fonts.load(font)))
      .then(paint)
      .catch(() => undefined); // keep the first drawing
  }
  return texture;
}
