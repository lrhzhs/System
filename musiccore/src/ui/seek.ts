import { currentPosition, type MusicCore } from "../api/client";
import type { PlayerSnapshot } from "../api/types";

/** How far the rewind / forward buttons and the arrow keys jump. */
export const SKIP_MS = 5000;

/** Where a jump by `deltaMs` lands: never before the start, never into the last half second. */
export function skipTarget(s: PlayerSnapshot, deltaMs: number, now = Date.now()): number {
  const dur = s.track?.durationMs ?? 0;
  const to = currentPosition(s, now) + deltaMs;
  const max = dur > 0 ? Math.max(0, dur - 500) : Number.MAX_SAFE_INTEGER;
  return Math.round(Math.min(max, Math.max(0, to)));
}

/** Jumps back (negative) or forward in the current song. */
export function seekBy(mc: MusicCore, s: PlayerSnapshot | null, deltaMs: number): Promise<void> {
  if (!s?.track) return Promise.resolve();
  return mc.seek(skipTarget(s, deltaMs));
}

/** Arrow keys outside text fields and sliders: ←/→ jump 5 s. Returns true when handled. */
export function arrowSkip(e: KeyboardEvent, mc: MusicCore, s: PlayerSnapshot | null): boolean {
  if (e.key !== "ArrowLeft" && e.key !== "ArrowRight") return false;
  if (e.altKey || e.ctrlKey || e.metaKey) return false;
  const el = e.target as HTMLElement | null;
  if (el?.closest("input, textarea, select, [contenteditable]")) return false;
  e.preventDefault();
  seekBy(mc, s, e.key === "ArrowLeft" ? -SKIP_MS : SKIP_MS).catch(() => {});
  return true;
}
