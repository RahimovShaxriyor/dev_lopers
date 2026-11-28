import { Component, Suspense, useEffect, useRef, useState, type ComponentType, type ReactNode } from 'react';
import { hasWebGL, useIsCompact, usePrefersReducedMotion } from '../hooks/useDevice';

export interface SceneProps {
  /** False when the visitor prefers reduced motion: the scene is drawn once and stays still. */
  animate: boolean;
  compact: boolean;
  onLowPerformance: () => void;
}

interface Scene3DProps<P extends object> {
  /** A React.lazy() scene: three.js is downloaded only when the scene is really shown. */
  scene: ComponentType<SceneProps & P>;
  /** Extra props for the scene (for example the colours of the current event). */
  sceneProps?: P;
  /** Static artwork for phones, devices without WebGL and loading time. */
  fallback: ReactNode;
  paused?: boolean;
}

/**
 * Phones get a lower-cost scene. Unsupported WebGL, rendering errors and sustained slow frames use
 * the fallback. Hidden/offscreen scenes and user motion preferences suspend animation.
 */
export function Scene3D<P extends object = object>({ scene: Scene, sceneProps, fallback, paused = false }: Scene3DProps<P>) {
  const compact = useIsCompact();
  const reducedMotion = usePrefersReducedMotion();
  const [lowPerformance, setLowPerformance] = useState(false);
  const container = useRef<HTMLDivElement>(null);
  const [isVisible, setIsVisible] = useState(true);
  const [pageVisible, setPageVisible] = useState(() => document.visibilityState !== 'hidden');

  useEffect(() => {
    const element = container.current;
    if (!element) {
      return;
    }
    const observer = new IntersectionObserver(([entry]) => setIsVisible(entry?.isIntersecting ?? false));
    observer.observe(element);
    return () => observer.disconnect();
  }, [compact]);

  useEffect(() => {
    const onVisibilityChange = () => setPageVisible(document.visibilityState !== 'hidden');
    document.addEventListener('visibilitychange', onVisibilityChange);
    return () => document.removeEventListener('visibilitychange', onVisibilityChange);
  }, []);

  if (lowPerformance || !hasWebGL()) {
    return <>{fallback}</>;
  }
  return (
    <div ref={container} style={{ width: '100%', height: '100%' }}>
      <SceneErrorBoundary fallback={fallback}>
        <Suspense fallback={fallback}>
          <Scene {...(sceneProps as P)} compact={compact} onLowPerformance={() => setLowPerformance(true)} animate={!paused && !reducedMotion && isVisible && pageVisible} />
        </Suspense>
      </SceneErrorBoundary>
    </div>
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
