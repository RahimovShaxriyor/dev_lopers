import { LazyMotion, MotionConfig } from 'motion/react';
import { Outlet, ScrollRestoration } from 'react-router';

/** Animation features load in their own chunk: the page renders (still) before they arrive. */
const loadMotionFeatures = () => import('./motionFeatures').then((module) => module.default);

/**
 * reducedMotion="user": every Motion animation follows the visitor's prefers-reduced-motion setting.
 * LazyMotion + m.* components (strict: a plain motion.* component is an error) keep the main chunk small.
 */
export function RootLayout() {
  return (
    <LazyMotion features={loadMotionFeatures} strict>
      <MotionConfig reducedMotion="user">
        <Outlet />
        <ScrollRestoration />
      </MotionConfig>
    </LazyMotion>
  );
}
