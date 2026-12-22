import { describe, expect, it } from "vitest";
import type { MusicCore } from "../src/api/client";
import { createFocusBridge } from "../src/api/focus";

/** A client that only records the focus calls. */
function fake() {
  const calls: string[] = [];
  const st = async () => null as never;
  const mc = {
    focusSessionStart: (s: string, label: string | null) => (calls.push(`start ${s}${label ? " " + label : ""}`), st()),
    focusSessionPause: () => (calls.push("pause"), st()),
    focusSessionResume: () => (calls.push("resume"), st()),
    focusSessionEnd: () => (calls.push("end"), st()),
  } as unknown as MusicCore;
  return { mc, calls };
}

describe("createFocusBridge", () => {
  it("turns timer states into session calls, only on changes", async () => {
    const { mc, calls } = fake();
    const b = createFocusBridge(mc);
    await b.update(null);
    await b.update({ mode: "focus", paused: false, key: 1, label: "Write report" });
    await b.update({ mode: "focus", paused: false, key: 1, label: "Write report" });
    await b.update({ mode: "focus", paused: true, key: 1 });
    await b.update({ mode: "focus", paused: false, key: 1 });
    await b.update({ mode: "break", paused: false, key: 2 });
    await b.update({ mode: "focus", paused: false, key: 3 });
    await b.update({ mode: "focus", paused: false, key: 4 }); // a new round of the same type
    await b.update({ mode: "review", paused: false, key: 5 });
    await b.update({ mode: "break", paused: false, long: true, key: 6 });
    await b.update(null);
    await b.update(null);
    expect(calls).toEqual([
      "start focus Write report",
      "pause",
      "resume",
      "start break",
      "start focus",
      "start focus",
      "start review",
      "start longBreak",
      "end",
    ]);
  });

  it("starts a session that begins paused, then pauses it", async () => {
    const { mc, calls } = fake();
    const b = createFocusBridge(mc);
    await b.update({ mode: "focus", paused: true, key: 1 });
    expect(calls).toEqual(["start focus", "pause"]);
  });

  it("keeps the order of calls and goes on after a failed call", async () => {
    const calls: string[] = [];
    const slow = (name: string, ms: number, fail = false) => () =>
      new Promise((ok, no) => setTimeout(() => (calls.push(name), fail ? no(new Error(name)) : ok(null)), ms));
    const mc = {
      focusSessionStart: slow("start", 30, true),
      focusSessionPause: slow("pause", 1),
      focusSessionEnd: slow("end", 1),
    } as unknown as MusicCore;
    const b = createFocusBridge(mc);
    const err = console.error;
    console.error = () => {};
    b.update({ mode: "focus", paused: false, key: 1 });
    b.update({ mode: "focus", paused: true, key: 1 });
    await b.update(null);
    console.error = err;
    expect(calls).toEqual(["start", "pause", "end"]);
  });

  it("reset forgets the last state", async () => {
    const { mc, calls } = fake();
    const b = createFocusBridge(mc);
    await b.update({ mode: "focus", paused: false, key: 1 });
    b.reset();
    await b.update({ mode: "focus", paused: false, key: 1 });
    expect(calls).toEqual(["start focus", "start focus"]);
  });
});
