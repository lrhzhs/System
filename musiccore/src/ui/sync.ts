import type { SyncLogEntry } from "../api/types";
import type { TextKey } from "../i18n";

type T = (key: TextKey, vars?: Record<string, string | number>) => string;

const CODES: Record<string, TextKey> = {
  nextcloudLogin: "syncErrLogin",
  nextcloudForbidden: "syncErrForbidden",
  nextcloudNotFound: "syncErrNotFound",
  nextcloudFull: "syncErrFull",
  nextcloudNoFolder: "syncErrNoFolder",
  nextcloudBadAddress: "syncErrBadAddress",
  nextcloudNeedsHttps: "syncErrNeedsHttps",
  nextcloudMissing: "syncErrMissing",
  syncNewerVersion: "syncErrNewer",
  syncBusy: "syncErrBusy",
  syncRepaired: "syncErrRepaired",
  syncTransferRunning: "syncErrTransfer",
  network: "syncErrOffline",
};

/** Readable text for a sync error code or error message; null if it is not a sync error. */
export function syncErrorText(t: T, message: string): string | null {
  const m = message.replace(/^(network|auth): /, "");
  const key = CODES[m] ?? (/^nextcloud \d+$/.test(m) || message.startsWith("network: ") ? "syncErrOffline" : undefined);
  return key ? t(key) : null;
}

/** One sync log line as a sentence. */
export function logText(t: T, e: SyncLogEntry): string {
  const [a, b] = e.detail.split("|");
  const device = (name: string | undefined) => (name === "this" ? t("syncLogThisDevice") : name || t("syncLogOtherDevice"));
  switch (e.kind) {
    case "conflict":
      if (a === "favorite") return t("syncLogConflictFavorite", { item: e.item, device: device(b) });
      if (a === "settings") return t("syncLogConflictSettings", { device: device(b) });
      return t("syncLogConflictPlaylist", { item: e.item, device: device(b) });
    case "sync":
      return t("syncLogReceived", { p: a ?? "0", s: b ?? "0" });
    case "upload":
      return t("syncLogUpload", { n: e.detail });
    case "download":
      return t("syncLogDownload", { n: e.detail });
    default:
      return t("syncLogError", { error: syncErrorText(t, e.detail) ?? e.detail });
  }
}

export function fmtBytes(n: number): string {
  if (n < 1024 * 1024) return `${Math.max(1, Math.round(n / 1024))} KB`;
  if (n < 1024 * 1024 * 1024) return `${(n / 1024 / 1024).toFixed(1)} MB`;
  return `${(n / 1024 / 1024 / 1024).toFixed(2)} GB`;
}
