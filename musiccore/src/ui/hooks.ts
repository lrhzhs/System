import { useCallback, useEffect, useReducer, useRef, useState } from "react";
import { currentPosition, type MusicCore } from "../api/client";
import type { Page, PlayerSnapshot } from "../api/types";

/** Live player snapshot (pushed by the backend on every change). */
export function usePlayer(mc: MusicCore): PlayerSnapshot | null {
  const [snap, setSnap] = useState<PlayerSnapshot | null>(null);
  useEffect(() => {
    let alive = true;
    const off = mc.on("state", (s) => alive && setSnap(s));
    mc.getState().then((s) => alive && setSnap((cur) => cur ?? s)).catch(() => {});
    return () => {
      alive = false;
      off();
    };
  }, [mc]);
  return snap;
}

/**
 * While playing and visible, asks the player for its real position now and then (soon after
 * a song starts or a seek, then every 2 s), so a screen that must stay exactly in step
 * (lyrics, seek bar) never drifts from the sound.
 */
export function usePositionResync(mc: MusicCore, s: PlayerSnapshot | null) {
  const playing = s?.status === "playing";
  const trackId = s?.track?.id;
  useEffect(() => {
    if (!playing) return;
    const resync = () => {
      if (document.visibilityState === "visible") mc.resyncState().catch(() => {});
    };
    const first = window.setTimeout(resync, 700);
    const every = window.setInterval(resync, 2000);
    return () => {
      window.clearTimeout(first);
      window.clearInterval(every);
    };
  }, [mc, playing, trackId]);
}

/** Position that advances while playing. Ticks twice a second, and only while visible. */
export function usePosition(s: PlayerSnapshot | null): number {
  const [, tick] = useReducer((x: number) => x + 1, 0);
  const playing = s?.status === "playing";
  useEffect(() => {
    if (!playing) return;
    const id = window.setInterval(() => {
      if (document.visibilityState === "visible") tick();
    }, 500);
    return () => window.clearInterval(id);
  }, [playing]);
  return s ? currentPosition(s) : 0;
}

const PAGE = 100;
const KEEP_PAGES = 8;

/**
 * Lazily paged list: only pages around what is on screen are loaded, at most
 * KEEP_PAGES are kept in memory. `key` changes reset it.
 */
export function usePaged<T>(fetch: (offset: number, limit: number) => Promise<Page<T>>, key: string) {
  const [total, setTotal] = useState<number | null>(null);
  const pages = useRef(new Map<number, T[]>());
  const loading = useRef(new Set<number>());
  const keyRef = useRef(key);
  const fetchRef = useRef(fetch);
  fetchRef.current = fetch;
  const [, force] = useReducer((x: number) => x + 1, 0);

  const load = useCallback((p: number) => {
    if (pages.current.has(p) || loading.current.has(p)) return;
    loading.current.add(p);
    const k = keyRef.current;
    fetchRef.current(p * PAGE, PAGE)
      .then((res) => {
        if (keyRef.current !== k) return;
        pages.current.delete(p);
        pages.current.set(p, res.items);
        while (pages.current.size > KEEP_PAGES) {
          const oldest = pages.current.keys().next().value as number;
          pages.current.delete(oldest);
        }
        setTotal(res.total);
        force();
      })
      .catch(() => {})
      .finally(() => loading.current.delete(p));
  }, []);

  useEffect(() => {
    keyRef.current = key;
    pages.current.clear();
    loading.current.clear();
    setTotal(null);
    load(0);
  }, [key, load]);

  const get = useCallback((i: number): T | undefined => pages.current.get(Math.floor(i / PAGE))?.[i % PAGE], []);

  const ensure = useCallback(
    (first: number, last: number) => {
      for (let p = Math.floor(first / PAGE); p <= Math.floor(last / PAGE); p++) load(p);
    },
    [load],
  );

  /** Replace one loaded item in place (e.g. after toggling a favorite). */
  const patch = useCallback((i: number, item: T) => {
    const page = pages.current.get(Math.floor(i / PAGE));
    if (page) {
      page[i % PAGE] = item;
      force();
    }
  }, []);

  return { total, get, ensure, patch };
}

/** Debounced callback (for sliders). */
export function useDebounced<A extends unknown[]>(fn: (...a: A) => void, ms: number) {
  const t = useRef<number>();
  const f = useRef(fn);
  f.current = fn;
  useEffect(() => () => window.clearTimeout(t.current), []);
  return useCallback(
    (...a: A) => {
      window.clearTimeout(t.current);
      t.current = window.setTimeout(() => f.current(...a), ms);
    },
    [ms],
  );
}
