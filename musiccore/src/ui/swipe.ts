import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type CSSProperties,
  type RefObject,
} from "react";

/** What a swipe in each direction does. Leave one out and that direction is not a gesture. */
export interface SwipeHandlers {
  left?: () => void;
  right?: () => void;
  up?: () => void;
  down?: () => void;
}

export interface SwipeState {
  /** Live offset of the finger (px) along the gesture's axis; 0 when idle. */
  x: number;
  y: number;
  /** True while the finger is down (no transition), false while snapping back or flying out. */
  dragging: boolean;
}

const KEY = "musiccore.swipe";
const EVENT = "musiccore-swipe";

/** Swipe gestures are on unless switched off in the settings (per device). */
export function swipeEnabled(): boolean {
  try {
    return localStorage.getItem(KEY) !== "off";
  } catch {
    return true;
  }
}

export function setSwipeEnabled(on: boolean) {
  try {
    localStorage.setItem(KEY, on ? "on" : "off");
  } catch {
    /* private mode: stays on for this session */
  }
  window.dispatchEvent(new Event(EVENT));
}

export function useSwipeEnabled(): boolean {
  const [on, setOn] = useState(swipeEnabled);
  useEffect(() => {
    const f = () => setOn(swipeEnabled());
    window.addEventListener(EVENT, f);
    window.addEventListener("storage", f);
    return () => {
      window.removeEventListener(EVENT, f);
      window.removeEventListener("storage", f);
    };
  }, []);
  return on;
}

/** Movement (px) before we decide which way the finger goes. */
const SLOP = 10;
/** A swipe counts past this distance, or past MIN_FLICK when it is quick. */
const DISTANCE = 70;
const MIN_FLICK = 30;
const FLICK_SPEED = 0.45; // px per ms

const reducedMotion = () =>
  typeof window !== "undefined" &&
  !!window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;

/**
 * Finger (or mouse) swipes on `ref`. Horizontal swipes with a handler make the element follow
 * the finger and fly out to the side; vertical ones report the offset for the caller to show.
 * A click that ends a swipe is swallowed, so buttons can be swiped too. Sliders, text fields
 * and links inside are left alone.
 */
export function useSwipe(
  ref: RefObject<HTMLElement | null>,
  handlers: SwipeHandlers,
  enabled = true,
): SwipeState {
  const [state, setState] = useState<SwipeState>({
    x: 0,
    y: 0,
    dragging: false,
  });
  const h = useRef(handlers);
  h.current = handlers;
  const timers = useRef<number[]>([]);
  const later = useCallback((fn: () => void, ms: number) => {
    timers.current.push(window.setTimeout(fn, ms));
  }, []);
  useEffect(
    () => () => timers.current.forEach((id) => window.clearTimeout(id)),
    [],
  );

  // The element can appear later (the cover after a video): follow whatever `ref` points at.
  const [node, setNode] = useState<HTMLElement | null>(null);
  useLayoutEffect(() => {
    if (ref.current !== node) setNode(ref.current);
  });

  useEffect(() => {
    const el = node;
    if (!el || !enabled) return;
    let start: { x: number; y: number; t: number; id: number } | null = null;
    let axis: "x" | "y" | null = null;
    let swallowClick = false;

    const reset = () => {
      start = null;
      axis = null;
      setState({ x: 0, y: 0, dragging: false });
    };
    const down = (e: PointerEvent) => {
      if (e.button !== 0 || start) return;
      const target = e.target as HTMLElement | null;
      if (target?.closest("input, textarea, select, a, [data-noswipe]")) return;
      start = {
        x: e.clientX,
        y: e.clientY,
        t: performance.now(),
        id: e.pointerId,
      };
      axis = null;
      swallowClick = false;
    };
    const move = (e: PointerEvent) => {
      if (!start || e.pointerId !== start.id) return;
      const dx = e.clientX - start.x;
      const dy = e.clientY - start.y;
      if (!axis) {
        if (Math.hypot(dx, dy) < SLOP) return;
        axis = Math.abs(dx) > Math.abs(dy) ? "x" : "y";
        const usable =
          axis === "x"
            ? h.current.left || h.current.right
            : h.current.up || h.current.down;
        if (!usable) {
          start = null;
          axis = null;
          return;
        }
        swallowClick = true;
        try {
          el.setPointerCapture(e.pointerId);
        } catch {
          /* pointer already gone */
        }
      }
      e.preventDefault();
      // Only follow the finger in a direction that does something; resist the other way.
      const follow = (d: number, neg?: () => void, pos?: () => void) =>
        (d < 0 && neg) || (d > 0 && pos) ? d : d / 5;
      setState(
        axis === "x"
          ? {
              x: follow(dx, h.current.left, h.current.right),
              y: 0,
              dragging: true,
            }
          : {
              x: 0,
              y: follow(dy, h.current.up, h.current.down),
              dragging: true,
            },
      );
    };
    const up = (e: PointerEvent) => {
      if (!start || e.pointerId !== start.id) return;
      const s = start;
      const ax = axis;
      start = null;
      axis = null;
      if (!ax) return;
      const d = ax === "x" ? e.clientX - s.x : e.clientY - s.y;
      const speed = Math.abs(d) / Math.max(1, performance.now() - s.t);
      const far =
        Math.abs(d) >= DISTANCE ||
        (Math.abs(d) >= MIN_FLICK && speed >= FLICK_SPEED);
      const fn =
        ax === "x"
          ? d < 0
            ? h.current.left
            : h.current.right
          : d < 0
            ? h.current.up
            : h.current.down;
      if (!far || !fn) {
        setState({ x: 0, y: 0, dragging: false });
        return;
      }
      if (ax === "y" || reducedMotion()) {
        setState({ x: 0, y: 0, dragging: false });
        fn();
        return;
      }
      // Fly out, change the song, come back in from the other side.
      const w = el.getBoundingClientRect().width || 300;
      const sign = d < 0 ? -1 : 1;
      setState({ x: sign * w, y: 0, dragging: false });
      later(() => {
        fn();
        setState({ x: -sign * w * 0.35, y: 0, dragging: true });
        later(() => setState({ x: 0, y: 0, dragging: false }), 30);
      }, 160);
    };
    const cancel = (e: PointerEvent) => {
      if (start && e.pointerId === start.id) reset();
    };
    const click = (e: MouseEvent) => {
      if (!swallowClick) return;
      swallowClick = false;
      e.preventDefault();
      e.stopPropagation();
    };

    el.addEventListener("pointerdown", down);
    el.addEventListener("pointermove", move);
    el.addEventListener("pointerup", up);
    el.addEventListener("pointercancel", cancel);
    el.addEventListener("click", click, true);
    return () => {
      el.removeEventListener("pointerdown", down);
      el.removeEventListener("pointermove", move);
      el.removeEventListener("pointerup", up);
      el.removeEventListener("pointercancel", cancel);
      el.removeEventListener("click", click, true);
    };
  }, [node, enabled, later]);

  return enabled ? state : { x: 0, y: 0, dragging: false };
}

/** Inline style that moves an element with the swipe. */
export function swipeStyle(
  s: SwipeState,
  fade = false,
): CSSProperties | undefined {
  if (!s.x && !s.y && !s.dragging) return undefined;
  const dist = Math.abs(s.x) + Math.abs(s.y);
  return {
    transform: `translate3d(${s.x}px, ${s.y}px, 0)`,
    transition: s.dragging
      ? "none"
      : "transform 0.16s ease-out, opacity 0.16s ease-out",
    opacity: fade ? Math.max(0.35, 1 - dist / 400) : undefined,
  };
}
