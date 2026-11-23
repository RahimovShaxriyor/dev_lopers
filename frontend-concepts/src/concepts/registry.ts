import type { ComponentType } from 'react';
import type { MessageKey } from '../shared/i18n/messages.ru';

/** What every concept provides: its own layout and its own four pages. */
export interface ConceptModule {
  Layout: ComponentType;
  Home: ComponentType;
  EventPage: ComponentType;
  SeatsPage: ComponentType;
  CheckoutPage: ComponentType;
}

export interface ConceptInfo {
  slug: 'neo-event' | 'minimal-luxury' | 'immersive';
  name: MessageKey;
  description: MessageKey;
  /** Preview colours for the concepts page. */
  swatch: readonly [string, string, string];
  load: () => Promise<ConceptModule>;
}

export const CONCEPTS: readonly ConceptInfo[] = [
  {
    slug: 'neo-event',
    name: 'concepts.neo.name',
    description: 'concepts.neo.text',
    swatch: ['#07060f', '#7c3aed', '#22d3ee'],
    load: () => import('./neo'),
  },
  {
    slug: 'minimal-luxury',
    name: 'concepts.luxury.name',
    description: 'concepts.luxury.text',
    swatch: ['#f7f3ee', '#1c1917', '#c8a46b'],
    load: () => import('./luxury'),
  },
  {
    slug: 'immersive',
    name: 'concepts.immersive.name',
    description: 'concepts.immersive.text',
    swatch: ['#120a1f', '#f97316', '#ec4899'],
    load: () => import('./immersive'),
  },
];

/** Links inside a concept: /concept/<slug>/event/3/seats ... */
export const conceptPaths = (slug: ConceptInfo['slug']) => ({
  home: `/concept/${slug}`,
  event: (id: number) => `/concept/${slug}/event/${id}`,
  seats: (id: number) => `/concept/${slug}/event/${id}/seats`,
  checkout: (id: number) => `/concept/${slug}/event/${id}/checkout`,
});
