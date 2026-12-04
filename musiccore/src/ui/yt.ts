import type { Track } from "../api/types";
import type { TextKey } from "../i18n";
import { syncErrorText } from "./sync";

type T = (key: TextKey, vars?: Record<string, string | number>) => string;

export const isVideo = (t: Track | null | undefined): boolean => t?.source === "youtube" && !!t.youtube;

/** Plays when a list is played: local songs, matched videos and videos the owner allows embedding. */
export const isPlayable = (t: Track | null | undefined): boolean =>
  !!t && (!t.youtube || t.youtube.matchedId != null || t.youtube.embeddable);

/** The id to put in the queue: a matched video plays its local file. */
export const queueId = (t: Track): number => t.youtube?.matchedId ?? t.id;

/** A thumbnail URL from YouTube's image host, or "" (keeps odd values out of img/CSS). */
export const safeThumb = (url: string | null | undefined): string =>
  url && /^https:\/\/i[0-9]?\.ytimg\.com\/[\w\-./]*$/.test(url) ? url : "";

export const watchUrl = (videoId: string) => `https://www.youtube.com/watch?v=${encodeURIComponent(videoId)}`;

export const YT_TERMS = "https://www.youtube.com/t/terms";
export const GOOGLE_PRIVACY = "https://policies.google.com/privacy";
export const GOOGLE_PERMISSIONS = "https://security.google.com/settings/security/permissions";

/** Readable text for errors from the plugin and the YouTube player. */
export function errorText(t: T, message: string): string {
  const m = message.replace(/^(network|auth): /, "");
  if (m === "youtubeHidden") return t("ytHiddenSkip");
  if (m === "youtubeQuota") return t("ytQuota");
  if (m === "youtubeNotConfigured") return t("ytNotConfigured");
  if (m === "unauthorized" || m === "invalid_grant") return t("ytExpired");
  const code = /^youtube:(\d+)$/.exec(m)?.[1];
  if (code === "101" || code === "150") return t("ytErrNotEmbeddable");
  if (code === "100") return t("ytErrRemoved");
  if (code) return t("ytErrOther", { code });
  const sync = syncErrorText(t, message);
  if (sync && !message.startsWith("network: ")) return sync;
  if (message.startsWith("network: ")) return t("ytOffline");
  return message;
}
