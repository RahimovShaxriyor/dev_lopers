/**
 * Colours of an event (poster, light beams, buttons). The backend has no images yet, so every event
 * gets one of these palettes, always the same for the same event id.
 */
const PALETTES = [
  ['#7c3aed', '#22d3ee', '#f472b6'],
  ['#2563eb', '#a855f7', '#22c55e'],
  ['#0e7490', '#14b8a6', '#facc15'],
  ['#b45309', '#f59e0b', '#7c2d12'],
  ['#1e3a8a', '#f59e0b', '#ec4899'],
  ['#047857', '#38bdf8', '#f97316'],
  ['#c026d3', '#fb923c', '#0ea5e9'],
  ['#db2777', '#8b5cf6', '#f8fafc'],
] as const;

export type Palette = (typeof PALETTES)[number];

export function paletteFor(eventId: number): Palette {
  return PALETTES[Math.abs(eventId) % PALETTES.length] ?? PALETTES[0];
}
