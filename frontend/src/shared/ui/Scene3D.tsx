import { Component, Suspense, type ComponentType, type ReactNode } from 'react';
import { hasWebGL, useIsCompact, usePrefersReducedMotion } from '../hooks/useDevice';

export interface SceneProps {
  /** False when the visitor prefers reduced motion: the scene is drawn once and stays still. */
  animate: boolean;
}

interface Scene3DProps<P extends object> {
  /** A React.lazy() scene: three.js is downloaded only when the scene is really shown. */
  scene: ComponentType<SceneProps & P>;
  /** Extra props for the scene (for example the colours of the current event). */
  sceneProps?: P;
  /** Static artwork for phones, devices without WebGL and loading time. */
  fallback: ReactNode;
}

/**
 * Shows a 3D scene only when it helps: on bigger screens with WebGL. Phones get the static artwork
 * (better battery and scrolling), and any WebGL error also falls back to it instead of breaking the page.
 */
export function Scene3D<P extends object = object>({ scene: Scene, sceneProps, fallback }: Scene3DProps<P>) {
  const compact = useIsCompact();
  const reducedMotion = usePrefersReducedMotion();
  if (compact || !hasWebGL()) {
    return <>{fallback}</>;
  }
  return (
    <SceneErrorBoundary fallback={fallback}>
      <Suspense fallback={fallback}>
        <Scene {...(sceneProps as P)} animate={!reducedMotion} />
      </Suspense>
    </SceneErrorBoundary>
  );
}

class SceneErrorBoundary extends Component<{ fallback: ReactNode; children: ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  render() {
    return this.state.failed ? this.props.fallback : this.props.children;
  }
}
