import { useEffect, useRef } from "react";
import { getMusicCore, type MusicCore } from "./client";
import type { FocusStatus, SessionType } from "./types";

/**
 * The host's timer, as the bridge needs it. FocusForest maps its `TimerState` to this:
 *
 *   { mode: timer.mode, paused: timer.pausedAt !== null, key: timer.startedAt,
 *     long: timer.mode === "break" && timer.durationMs >= settings.longBreakMin * 60_000,
 *     label: taskTitle }
 *
 * `null` (or `mode: null`) means no timer runs.
 */
export interface FocusTimer {
  mode: "focus" | "review" | "break" | null;
  paused: boolean;
  /** A break of the long length. */
  long?: boolean;
  /** Changes when a new session starts, even of the same type (e.g. the timer's start time). */
  key?: string | number | null;
  /** Shown in MusicCore's status line (e.g. the task). */
  label?: string | null;
}

export interface FocusBridge {
  /** Report the timer's current state; only changes cause calls. Calls run in order. */
  update(timer: FocusTimer | null): Promise<FocusStatus | null>;
  /** Forget what was reported (the next update starts a session again). */
  reset(): void;
}

const sessionOf = (t: FocusTimer | null): SessionType | null =>
  !t || !t.mode ? null : t.mode === "break" ? (t.long ? "longBreak" : "break") : t.mode;

/** Turns timer states into focus-mode calls (start, pause, resume, end). */
export function createFocusBridge(mc: MusicCore = getMusicCore()): FocusBridge {
  let last: { session: SessionType | null; paused: boolean; key: unknown } = { session: null, paused: false, key: null };
  let chain: Promise<FocusStatus | null> = Promise.resolve(null);

  const run = (f: () => Promise<FocusStatus | null>) => {
    chain = chain.then(f, f).catch((e) => {
      console.error("musiccore focus", e);
      return null;
    });
    return chain;
  };

  return {
    update(timer) {
      const session = sessionOf(timer);
      const paused = !!timer?.paused;
      const key = timer?.key ?? null;
      const prev = last;
      if (session === prev.session && paused === prev.paused && (session === null || key === prev.key)) return chain;
      last = { session, paused, key };
      if (session === null) return prev.session === null ? chain : run(() => mc.focusSessionEnd());
      if (session !== prev.session || key !== prev.key) {
        return run(async () => {
          const st = await mc.focusSessionStart(session, timer?.label ?? null);
          return paused ? mc.focusSessionPause() : st;
        });
      }
      return run(() => (paused ? mc.focusSessionPause() : mc.focusSessionResume()));
    },
    reset() {
      last = { session: null, paused: false, key: null };
    },
  };
}

/**
 * React hook for the host app: reports the timer to MusicCore whenever it changes.
 *
 *   useFocusSession(timer ? { mode: timer.mode, paused: timer.pausedAt !== null, key: timer.startedAt, ... } : null);
 */
export function useFocusSession(timer: FocusTimer | null, mc?: MusicCore): void {
  const bridge = useRef<FocusBridge | null>(null);
  bridge.current ??= createFocusBridge(mc);
  const session = sessionOf(timer);
  const paused = !!timer?.paused;
  const key = timer?.key ?? null;
  const label = timer?.label ?? null;
  useEffect(() => {
    void bridge.current!.update(session ? { mode: timer!.mode, paused, long: session === "longBreak", key, label } : null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [session, paused, key]);
}
