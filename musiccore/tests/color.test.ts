import { describe, expect, it } from "vitest";
import { pickTint, tintStyle } from "../src/ui/color";

function image(pixels: [number, number, number][]): Uint8ClampedArray {
  const d = new Uint8ClampedArray(pixels.length * 4);
  pixels.forEach(([r, g, b], i) => d.set([r, g, b, 255], i * 4));
  return d;
}

describe("cover colour", () => {
  it("picks the colourful hue, not the dark or grey background", () => {
    const px: [number, number, number][] = [];
    for (let i = 0; i < 600; i++) px.push([20, 20, 22]); // near black
    for (let i = 0; i < 300; i++) px.push([128, 128, 128]); // grey
    for (let i = 0; i < 124; i++) px.push([230, 120, 40]); // orange
    const t = pickTint(image(px))!;
    expect(t).not.toBeNull();
    expect(t.h).toBeGreaterThanOrEqual(20);
    expect(t.h).toBeLessThanOrEqual(35);
    expect(t.s).toBeGreaterThan(0.5);
  });

  it("keeps the app colour for grey covers", () => {
    const px: [number, number, number][] = [];
    for (let i = 0; i < 1024; i++)
      px.push(i % 2 ? [200, 200, 200] : [40, 40, 40]);
    expect(pickTint(image(px))).toBeNull();
    expect(tintStyle(null)).toBeUndefined();
  });

  it("makes a light accent and a dark wash", () => {
    const s = tintStyle({ h: 210, s: 0.95 })!;
    expect(s["--mc-accent"]).toBe("hsl(210 80% 66%)");
    expect(s["--np-wash"]).toBe("hsl(210 60% 22%)");
  });
});
