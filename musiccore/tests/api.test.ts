import { describe, expect, it } from "vitest";
import { currentPosition, isCompatible, MUSICCORE_API_VERSION } from "../src/api/client";
import type { PlayerSnapshot } from "../src/api/types";

describe("isCompatible", () => {
  it("accepts the same major with an equal or newer minor", () => {
    expect(isCompatible("1.0.0", "1.7.0")).toBe(true);
    expect(isCompatible("1.7.0", "1.7.0")).toBe(true);
    expect(isCompatible("1.8.0", "1.7.0")).toBe(false);
    expect(isCompatible("2.0.0", "1.7.0")).toBe(false);
    expect(isCompatible("1.0.0")).toBe(true);
  });
  it("is the version the plugin reports", () => {
    expect(MUSICCORE_API_VERSION).toBe("1.7.0");
  });
});

describe("currentPosition", () => {
  const snap = (status: PlayerSnapshot["status"]) =>
    ({ status, positionMs: 1000, positionAt: 10_000, track: { durationMs: 5000 } }) as unknown as PlayerSnapshot;
  it("moves on while playing and stops at the end", () => {
    expect(currentPosition(snap("playing"), 12_000)).toBe(3000);
    expect(currentPosition(snap("playing"), 99_000)).toBe(5000);
    expect(currentPosition(snap("paused"), 12_000)).toBe(1000);
  });
});

describe("resyncState", () => {
  it("hands out a fresh snapshot, never an older one", async () => {
    const { MusicCore } = await import("../src/api/client");
    const mc = new MusicCore();
    const seen: number[] = [];
    // No Tauri here: feed getState by hand and listen without the backend.
    (mc as unknown as { ensureListening: () => void }).ensureListening = () => {};
    mc.on("state", (s) => seen.push(s.positionMs));
    let next = { positionMs: 1000, positionAt: 2000 };
    (mc as unknown as { getState: () => Promise<unknown> }).getState = async () => ({ ...next, status: "playing" });
    await mc.resyncState();
    (mc as unknown as { lastStateAt: number }).lastStateAt = 5000; // a newer push arrived meanwhile
    next = { positionMs: 1500, positionAt: 4000 };
    await mc.resyncState();
    next = { positionMs: 9000, positionAt: 6000 };
    await mc.resyncState();
    expect(seen).toEqual([1000, 9000]);
  });
});

describe("5-second jumps", () => {
  it("land inside the song", async () => {
    const { skipTarget } = await import("../src/ui/seek");
    const s = { status: "paused", positionMs: 3000, positionAt: 0, track: { durationMs: 200000 } } as never;
    expect(skipTarget(s, -5000, 0)).toBe(0);
    expect(skipTarget(s, 5000, 0)).toBe(8000);
    const end = { status: "playing", positionMs: 197000, positionAt: 1000, track: { durationMs: 200000 } } as never;
    expect(skipTarget(end, 5000, 2000)).toBe(199500);
  });
});
