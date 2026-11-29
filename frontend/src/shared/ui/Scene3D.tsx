import { Component, Suspense, useEffect, useState, type ComponentType, type ReactNode } from 'react';
import { hardwareHints, hasWebGL, prefersSaveData, useIsCompact, usePrefersReducedMotion } from '../hooks/useDevice';
import { chooseTier, tierAfterMeasure, type SceneTier } from './sceneQuality';

export interface SceneProps {
  /** False when the scene must not move (reduced motion, paused, offscreen, hidden tab): it shows a still frame. */
  animate: boolean;
  /** Quality tier (sceneQuality.ts). A change of tier mounts a new canvas. */
  tier: Exclude<SceneTier, 'poster'>;
  /** The scene reports its frame rate once, after measuring a drop (the first one comes about 2 s after it starts moving); slow devices get a lower tier for the rest of the visit. */
  onFrameRate: (fps: number) => void;
  /** Reduced motion: the still frame is a chosen, well lit moment of the show, not the first frame. */
  still: boolean;
}

interface Scene3DProps<P extends object> {
  /** A React.lazy() scene: three.js is downloaded only when the scene is really shown. */
  scene: ComponentType<SceneProps & P>;
  /** Extra props for the scene (for example the colours of the current event). */
  sceneProps?: P;
  /** Static artwork for devices without WebGL, data saver, too slow devices and loading time. */
  fallback: ReactNode;
  /** The visitor paused the animation. */
  paused?: boolean;
}

const RANK: Record<SceneTier, number> = { poster: 0, low: 1, high: 2 };
const lower = (a: SceneTier, b: SceneTier): SceneTier => (RANK[a] <= RANK[b] ? a : b);

/**
 * The tier the frame-rate check allowed, kept for the whole visit: coming back to the home page mounts a new
 * Scene3D, and a device that was too slow must not start in the full tier again.
 */
let measuredForVisit: SceneTier = 'high';

/**
 * Shows a 3D scene in the quality the device can afford: full on desktop, a lighter tier on phones and weak
 * computers, the static artwork without WebGL or with data saver. A slow first measurement lowers the tier,
 * any WebGL error falls back to the artwork, and the scene stops moving while it is offscreen or the tab is hidden.
 */
export function Scene3D<P extends object = object>({ scene: Scene, sceneProps, fallback, paused = false }: Scene3DProps<P>) {
  const compact = useIsCompact();
  const reducedMotion = usePrefersReducedMotion();
  const [measuredTier, setMeasuredTier] = useState<SceneTier>(() => measuredForVisit);
  const [container, setContainer] = useState<HTMLDivElement | null>(null);
  const onScreen = useOnScreen(container);
  const tier = lower(
    chooseTier({ webgl: hasWebGL(), compact, saveData: prefersSaveData(), ...hardwareHints() }),
    measuredTier,
  );

  if (tier === 'poster') {
    return <>{fallback}</>;
  }
  const onFrameRate = (fps: number) => {
    const allowed = tierAfterMeasure(tier, fps);
    if (allowed === tier) {
      return; // fast enough: a later, larger tier (wider window) may still be tried
    }
    measuredForVisit = lower(measuredForVisit, allowed);
    setMeasuredTier(measuredForVisit);
  };
  return (
    <div ref={setContainer} style={{ width: '100%', height: '100%' }}>
      <SceneErrorBoundary fallback={fallback}>
        <Suspense fallback={fallback}>
          <Scene
            key={tier}
            {...(sceneProps as P)}
            tier={tier}
            still={reducedMotion}
            animate={!paused && !reducedMotion && onScreen}
            onFrameRate={onFrameRate}
          />
        </Suspense>
      </SceneErrorBoundary>
    </div>
  );
}

/** True while the element is in the viewport and the tab is visible. */
function useOnScreen(element: HTMLElement | null): boolean {
  const [inView, setInView] = useState(true);
  const [pageVisible, setPageVisible] = useState(() => document.visibilityState !== 'hidden');

  useEffect(() => {
    if (!element || typeof IntersectionObserver === 'undefined') {
      return;
    }
    const observer = new IntersectionObserver(([entry]) => setInView(entry?.isIntersecting ?? true));
    observer.observe(element);
    return () => observer.disconnect();
  }, [element]);

  useEffect(() => {
    const onChange = () => setPageVisible(document.visibilityState !== 'hidden');
    document.addEventListener('visibilitychange', onChange);
    return () => document.removeEventListener('visibilitychange', onChange);
  }, []);

  return inView && pageVisible;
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
