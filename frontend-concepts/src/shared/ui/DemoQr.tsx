import { seededRandom } from '../domain/random';

const SIZE = 25;

/**
 * Looks like a QR code but encodes nothing: it is a picture for the demo success screen.
 * The real ticket QR comes from ticket-service (qrToken).
 */
export function DemoQr({ seed, label, className }: { seed: number; label: string; className?: string }) {
  const random = seededRandom(seed);
  const cells: { x: number; y: number }[] = [];
  for (let y = 0; y < SIZE; y++) {
    for (let x = 0; x < SIZE; x++) {
      if (!inFinder(x, y) && random() > 0.52) {
        cells.push({ x, y });
      }
    }
  }
  return (
    <svg className={className} viewBox={`-2 -2 ${SIZE + 4} ${SIZE + 4}`} role="img" aria-label={label}>
      <rect x="-2" y="-2" width={SIZE + 4} height={SIZE + 4} fill="#fff" />
      {[
        [0, 0],
        [SIZE - 7, 0],
        [0, SIZE - 7],
      ].map(([x = 0, y = 0]) => (
        <g key={`${x}-${y}`}>
          <rect x={x} y={y} width="7" height="7" fill="#111" />
          <rect x={x + 1} y={y + 1} width="5" height="5" fill="#fff" />
          <rect x={x + 2} y={y + 2} width="3" height="3" fill="#111" />
        </g>
      ))}
      {cells.map((cell) => (
        <rect key={`${cell.x}-${cell.y}`} x={cell.x} y={cell.y} width="1" height="1" fill="#111" />
      ))}
    </svg>
  );
}

function inFinder(x: number, y: number): boolean {
  const near = (value: number, start: number) => value >= start && value < start + 8;
  return (near(x, 0) && near(y, 0)) || (near(x, SIZE - 8) && near(y, 0)) || (near(x, 0) && near(y, SIZE - 8));
}
