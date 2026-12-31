import { useEffect, useState } from "react";
import { coverUrl } from "../api/client";
import type { Track } from "../api/types";

/** A cover's colour as hue (0–360) and saturation (0–1). */
export interface Tint {
  h: number;
  s: number;
}

const cache = new Map<number, Tint | null>();

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  r /= 255;
  g /= 255;
  b /= 255;
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  const h =
    max === r
      ? (g - b) / d + (g < b ? 6 : 0)
      : max === g
        ? (b - r) / d + 2
        : (r - g) / d + 4;
  return [h * 60, s, l];
}

/**
 * The cover's most striking colour: hues are weighed by how colourful and how common they
 * are, ignoring near-black, near-white and grey pixels. Null for grey covers.
 */
export function pickTint(data: Uint8ClampedArray): Tint | null {
  const bins = new Array<number>(36).fill(0);
  const sat = new Array<number>(36).fill(0);
  let total = 0;
  for (let i = 0; i < data.length; i += 4) {
    if (data[i + 3] < 128) continue;
    const [h, s, l] = rgbToHsl(data[i], data[i + 1], data[i + 2]);
    total++;
    if (l < 0.12 || l > 0.92 || s < 0.18) continue;
    const w = s * (1 - Math.abs(l - 0.5));
    const b = Math.floor(h / 10) % 36;
    bins[b] += w;
    sat[b] += s * w;
  }
  if (!total) return null;
  // Neighbouring bins together, so a hue split across a bin edge still wins.
  let best = -1;
  let bestW = 0;
  for (let b = 0; b < 36; b++) {
    const w = bins[(b + 35) % 36] * 0.5 + bins[b] + bins[(b + 1) % 36] * 0.5;
    if (w > bestW) {
      bestW = w;
      best = b;
    }
  }
  // Too little colour to be worth it: keep the app's own green.
  if (best < 0 || bestW / total < 0.04) return null;
  return {
    h: best * 10 + 5,
    s: Math.min(1, sat[best] / Math.max(bins[best], 1e-6)),
  };
}

function load(id: number): Promise<Tint | null> {
  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.decoding = "async";
    img.onload = () => {
      try {
        const c = document.createElement("canvas");
        c.width = c.height = 32;
        const ctx = c.getContext("2d", { willReadFrequently: true });
        if (!ctx) return resolve(null);
        ctx.drawImage(img, 0, 0, 32, 32);
        resolve(pickTint(ctx.getImageData(0, 0, 32, 32).data));
      } catch {
        resolve(null);
      }
    };
    img.onerror = () => resolve(null);
    img.src = coverUrl(id);
  });
}

/** Colour of the song's cover (local songs only; null until known or when grey). */
export function useCoverTint(track: Track | null): Tint | null {
  const id = track && !track.youtube && track.id >= 0 ? track.id : null;
  const [tint, setTint] = useState<Tint | null>(() =>
    id != null ? (cache.get(id) ?? null) : null,
  );
  useEffect(() => {
    if (id == null) return setTint(null);
    if (cache.has(id)) return setTint(cache.get(id) ?? null);
    let live = true;
    load(id).then((t) => {
      cache.set(id, t);
      if (cache.size > 300) cache.delete(cache.keys().next().value as number);
      if (live) setTint(t);
    });
    return () => {
      live = false;
    };
  }, [id]);
  return tint;
}

/**
 * CSS variables that recolour a screen after the cover: the accent (buttons, sliders,
 * selected options) in a light, readable shade and a dark wash for the background.
 */
export function tintStyle(t: Tint | null): Record<string, string> | undefined {
  if (!t) return undefined;
  const s = Math.round(Math.min(0.8, Math.max(0.45, t.s)) * 100);
  return {
    "--mc-accent": `hsl(${t.h} ${s}% 66%)`,
    "--mc-accent-ink": `hsl(${t.h} 60% 10%)`,
    "--np-wash": `hsl(${t.h} ${Math.min(s, 60)}% 22%)`,
  };
}
