import { createBrowserRouter, Navigate, type RouteObject } from 'react-router';
import { CONCEPTS, type ConceptInfo, type ConceptModule } from '../concepts/registry';
import { ConceptsPage } from './ConceptsPage';
import { NotFoundPage } from './NotFoundPage';
import { RootLayout } from './RootLayout';

/** Every concept is its own code chunk: opening one concept never downloads the others. */
function conceptRoute(concept: ConceptInfo): RouteObject {
  const page = (pick: (module: ConceptModule) => ConceptModule[keyof ConceptModule]) => async () => ({
    Component: pick(await concept.load()),
  });
  return {
    path: `concept/${concept.slug}`,
    lazy: page((module) => module.Layout),
    children: [
      { index: true, lazy: page((module) => module.Home) },
      { path: 'event/:eventId', lazy: page((module) => module.EventPage) },
      { path: 'event/:eventId/seats', lazy: page((module) => module.SeatsPage) },
      { path: 'event/:eventId/checkout', lazy: page((module) => module.CheckoutPage) },
    ],
  };
}

export const router = createBrowserRouter([
  {
    element: <RootLayout />,
    children: [
      { index: true, element: <Navigate to="/concepts" replace /> },
      { path: 'concepts', element: <ConceptsPage /> },
      ...CONCEPTS.map(conceptRoute),
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]);
