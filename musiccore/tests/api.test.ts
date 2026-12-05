import { describe, expect, it } from "vitest";
import { currentPosition, isCompatible, MUSICCORE_API_VERSION } from "../src/api/client";
import type { PlayerSnapshot } from "../src/api/types";

describe("isCompatible", () => {
  it("accepts the same major with an equal or newer minor", () => {
    expect(isCompatible("1.0.0", "1.5.0")).toBe(true);
    expect(isCompatible("1.5.0", "1.5.0")).toBe(true);
    expect(isCompatible("1.6.0", "1.5.0")).toBe(false);
    expect(isCompatible("2.0.0", "1.5.0")).toBe(false);
    expect(isCompatible("1.0.0")).toBe(true);
  });
  it("is the version the plugin reports", () => {
    expect(MUSICCORE_API_VERSION).toBe("1.5.0");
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
