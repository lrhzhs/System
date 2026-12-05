import { describe, expect, it } from "vitest";
import { dicts, translate } from "../src/i18n";
import { syncErrorText } from "../src/ui/sync";
import { fmtTime, fmtTotal } from "../src/ui/format";

// Plural strings ("{n} song|{n} songs") repeat a placeholder; compare the names.
const vars = (s: string) => [...new Set([...s.matchAll(/\{(\w+)\}/g)].map((m) => m[1]))].sort();

describe("texts", () => {
  it("German and English have the same keys and placeholders, none empty", () => {
    expect(Object.keys(dicts.en).sort()).toEqual(Object.keys(dicts.de).sort());
    for (const k of Object.keys(dicts.de) as (keyof typeof dicts.de)[]) {
      expect(vars(dicts.en[k]), k).toEqual(vars(dicts.de[k]));
      expect(dicts.de[k].trim(), k).not.toBe("");
      expect(dicts.en[k].trim(), k).not.toBe("");
    }
  });
  it("fills placeholders", () => {
    expect(translate("en", "downloadStarted", { n: 3 })).toBe("Download started (3)");
    expect(translate("de", "focusLastUsedName", { name: "Deep Work" })).toBe("Zuletzt genutzte (Deep Work)");
  });
});

describe("sync errors", () => {
  const t = (k: keyof typeof dicts.en) => dicts.en[k];
  it("maps the plugin's codes", () => {
    expect(syncErrorText(t, "auth: nextcloudLogin")).toBe(dicts.en.syncErrLogin);
    expect(syncErrorText(t, "network: timed out")).toBe(dicts.en.syncErrOffline);
    expect(syncErrorText(t, "nextcloud 502")).toBe(dicts.en.syncErrOffline);
    expect(syncErrorText(t, "something else")).toBeNull();
  });
});

describe("format", () => {
  it("formats times", () => {
    expect(fmtTime(65_000)).toBe("1:05");
    expect(fmtTime(3_725_000)).toBe("1:02:05");
    expect(fmtTime(-5)).toBe("0:00");
    expect(fmtTotal(90 * 60_000)).toBe("1 h 30 min");
  });
});
