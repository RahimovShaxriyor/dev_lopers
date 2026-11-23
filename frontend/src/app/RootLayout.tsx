import { MotionConfig } from 'motion/react';
import { Outlet, ScrollRestoration } from 'react-router';

/** reducedMotion="user": every Motion animation follows the visitor's prefers-reduced-motion setting. */
export function RootLayout() {
  return (
    <MotionConfig reducedMotion="user">
      <Outlet />
      <ScrollRestoration />
    </MotionConfig>
  );
}
