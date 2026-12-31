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
  // Play services: DEVELOPER_ERROR (10) = package name / certificate not registered for the OAuth client.
  if (/^signInFailed: .*(\b10\b|DEVELOPER_ERROR)/.test(m)) return t("ytNotRegistered");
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

export interface YtLink {
  /** Video id, or null for a playlist-only link. */
  video: string | null;
  /** Playlist id, if the link has one. */
  list: string | null;
  /** Start position in seconds. */
  start: number;
}

const VIDEO_ID = /^[\w-]{11}$/;
const LIST_ID = /^[\w-]{10,64}$/;

/** Reads a YouTube link (youtu.be, watch, shorts, embed, live, music.youtube.com, playlist) or a bare video id. */
export function parseYouTubeLink(text: string): YtLink | null {
  const s = text.trim();
  if (VIDEO_ID.test(s)) return { video: s, list: null, start: 0 };
  let u: URL;
  try {
    u = new URL(/^[a-z]+:\/\//i.test(s) ? s : "https://" + s);
  } catch {
    return null;
  }
  const host = u.hostname.replace(/^(www|m|music)\./, "");
  if (u.protocol !== "https:" && u.protocol !== "http:") return null;
  let video: string | null = null;
  if (host === "youtu.be") video = u.pathname.split("/")[1] || null;
  else if (host === "youtube.com" || host === "youtube-nocookie.com") {
    const parts = u.pathname.split("/").filter(Boolean);
    if (parts[0] === "watch") video = u.searchParams.get("v");
    else if (["shorts", "embed", "live", "v"].includes(parts[0] ?? "") && parts[1] !== "videoseries") video = parts[1] ?? null;
  } else return null;
  if (video && !VIDEO_ID.test(video)) video = null;
  const l = u.searchParams.get("list");
  const list = l && LIST_ID.test(l) ? l : null;
  if (!video && !list) return null;
  const t = u.searchParams.get("t") ?? u.searchParams.get("start") ?? "";
  const m = /^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s?)?$/.exec(t);
  const start = m ? Number(m[1] ?? 0) * 3600 + Number(m[2] ?? 0) * 60 + Number(m[3] ?? 0) : 0;
  return { video, list, start };
}
