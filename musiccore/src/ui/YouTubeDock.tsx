import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { currentPosition, getMusicCore, type MusicCore } from "../api/client";
import type { PlayerSnapshot, YtInfo, YtReport } from "../api/types";
import { getLanguage, translate, type Lang, type TextKey } from "../i18n";
import { usePlayer } from "./hooks";
import { Icon } from "./icons";
import { watchUrl } from "./yt";

const EMBED_ORIGIN = "https://www.youtube-nocookie.com";
/** How often the position goes back to MusicCore while a video plays. */
const PROGRESS_MS = 5000;

/** The official embedded player (privacy-enhanced mode), controllable via postMessage. */
export function youtubeEmbedUrl(videoId: string, startMs: number, autoplay: boolean): string {
  const origin = typeof location !== "undefined" && /^https?:/.test(location.origin) ? `&origin=${encodeURIComponent(location.origin)}` : "";
  const start = Math.floor(startMs / 1000);
  return (
    `${EMBED_ORIGIN}/embed/${encodeURIComponent(videoId)}?enablejsapi=1&playsinline=1&rel=0&iv_load_policy=3` +
    `&autoplay=${autoplay ? 1 : 0}${start > 0 ? `&start=${start}` : ""}${origin}`
  );
}

/** Embed URL for a pasted link: a video (optionally inside its playlist) or a whole playlist. */
export function linkEmbedUrl(link: { video: string | null; list: string | null; start: number }): string {
  const origin = typeof location !== "undefined" && /^https?:/.test(location.origin) ? `&origin=${encodeURIComponent(location.origin)}` : "";
  const path = link.video ? encodeURIComponent(link.video) : "videoseries";
  const list = link.list ? `&list=${encodeURIComponent(link.list)}` : "";
  const start = link.video && link.start > 0 ? `&start=${link.start}` : "";
  return `${EMBED_ORIGIN}/embed/${path}?enablejsapi=1&playsinline=1&rel=0&iv_load_policy=3&autoplay=1${list}${start}${origin}`;
}

export interface YouTubeDockProps {
  /** Client to use; defaults to the window-wide instance. */
  client?: MusicCore;
  lang?: Lang;
  className?: string;
}

/**
 * Plays the YouTube videos in MusicCore's queue in the official YouTube player, always
 * visible (YouTube does not allow hidden or background playback). Renders nothing while a
 * local song plays.
 *
 * <MusicPanel> contains one. A host that wants videos to keep playing while the panel is
 * not shown mounts exactly one <YouTubeDock> somewhere visible and passes
 * `youtubeDock={false}` to <MusicPanel>. Videos pause while no dock is mounted or the
 * window is hidden.
 */
export function YouTubeDock({ client, lang: hostLang, className = "" }: YouTubeDockProps) {
  const mc = useMemo(() => client ?? getMusicCore(), [client]);
  const lang = hostLang ?? getLanguage();
  const snap = usePlayer(mc);
  const visible = usePageVisible();
  const [big, setBig] = useState(false);

  // Tell MusicCore whether a player can be seen; it pauses videos and skips to local
  // songs otherwise.
  useEffect(() => {
    mc.youtubeSetReady(visible).catch(() => {});
  }, [mc, visible]);
  useEffect(() => () => void mc.youtubeSetReady(false).catch(() => {}), [mc]);

  const track = snap?.track;
  const video = track?.source === "youtube" ? track.youtube : null;
  if (!snap || !track || !video) return null;
  const t = (k: TextKey) => translate(lang, k);

  return (
    <section className={"mc-yt-dock" + (big ? " mc-yt-big" : "") + (className ? " " + className : "")} aria-label={t("ytPlayer")} translate="no">
      <Frame key={video.videoId} mc={mc} video={video} snap={snap} title={track.title} />
      <div className="mc-yt-info">
        <span className="mc-src mc-src-youtube">{t("youtube")}</span>
        <div className="mc-yt-title" title={track.title}>
          {track.title}
        </div>
        <div className="mc-muted mc-ellipsis">{video.channel}</div>
        <div className="mc-yt-actions">
          <button className="mc-btn" onClick={() => mc.openExternal(watchUrl(video.videoId)).catch(() => {})}>
            {t("ytOpen")}
          </button>
          <button className="mc-icon-btn mc-yt-size" aria-label={t(big ? "ytSmaller" : "ytBigger")} title={t(big ? "ytSmaller" : "ytBigger")} onClick={() => setBig((b) => !b)}>
            <Icon name={big ? "fullscreenExit" : "fullscreen"} size={18} />
          </button>
        </div>
      </div>
    </section>
  );
}

function usePageVisible(): boolean {
  const get = () => typeof document === "undefined" || document.visibilityState !== "hidden";
  const [v, setV] = useState(get);
  useEffect(() => {
    const h = () => setV(get());
    document.addEventListener("visibilitychange", h);
    return () => document.removeEventListener("visibilitychange", h);
  }, []);
  return v;
}

/** One video. Keyed by video id: the next video gets a fresh player. */
function Frame({ mc, video, snap, title }: { mc: MusicCore; video: YtInfo; snap: PlayerSnapshot; title: string }) {
  const frame = useRef<HTMLIFrameElement>(null);
  const [ready, setReady] = useState(false);
  const live = useRef({ state: -2, timeMs: 0, lastProgress: 0 });
  const videoId = video.videoId;
  const want = snap.status === "playing";
  const wantRef = useRef(want);
  wantRef.current = want;

  // The URL is fixed for this player; later changes go through commands.
  const src = useMemo(() => youtubeEmbedUrl(videoId, currentPosition(snap), want), [videoId]); // eslint-disable-line react-hooks/exhaustive-deps

  const send = useCallback((func: string, args: unknown[] = []) => {
    frame.current?.contentWindow?.postMessage(JSON.stringify({ event: "command", func, args, id: 1, channel: "widget" }), EMBED_ORIGIN);
  }, []);
  const report = useCallback((r: YtReport) => void mc.youtubeReport(videoId, r).catch(() => {}), [mc, videoId]);

  // Messages from the player.
  useEffect(() => {
    const onState = (s: number) => {
      const l = live.current;
      if (s === l.state) return;
      l.state = s;
      const positionMs = Math.round(l.timeMs);
      if (s === 1) report({ kind: "playing", positionMs });
      else if (s === 2) report({ kind: "paused", positionMs });
      else if (s === 0) report({ kind: "ended" });
    };
    const h = (e: MessageEvent) => {
      if (e.source !== frame.current?.contentWindow || e.origin !== EMBED_ORIGIN) return;
      let d: { event?: string; info?: unknown } | null = null;
      try {
        d = typeof e.data === "string" ? JSON.parse(e.data) : e.data;
      } catch {
        return;
      }
      if (!d || typeof d !== "object") return;
      const l = live.current;
      if (d.event === "onReady") setReady(true);
      else if (d.event === "initialDelivery" || d.event === "infoDelivery") {
        setReady(true);
        const info = (d.info ?? {}) as { currentTime?: number; playerState?: number };
        if (typeof info.currentTime === "number") l.timeMs = info.currentTime * 1000;
        if (typeof info.playerState === "number") onState(info.playerState);
        const now = Date.now();
        if (l.state === 1 && typeof info.currentTime === "number" && now - l.lastProgress >= PROGRESS_MS) {
          l.lastProgress = now;
          report({ kind: "progress", positionMs: Math.round(l.timeMs) });
        }
      } else if (d.event === "onStateChange" && typeof d.info === "number") onState(d.info);
      else if (d.event === "onError") report({ kind: "error", code: Number(d.info) || 0 });
    };
    window.addEventListener("message", h);
    return () => window.removeEventListener("message", h);
  }, [report]);

  // Handshake: repeat until the player answers.
  useEffect(() => {
    if (ready) return;
    const hello = () => frame.current?.contentWindow?.postMessage(JSON.stringify({ event: "listening", id: 1, channel: "widget" }), EMBED_ORIGIN);
    hello();
    const id = window.setInterval(hello, 400);
    return () => window.clearInterval(id);
  }, [ready]);

  // Errors and state changes arrive only after subscribing (as YouTube's iframe_api does).
  useEffect(() => {
    if (!ready) return;
    send("addEventListener", ["onStateChange"]);
    send("addEventListener", ["onError"]);
  }, [ready, send]);

  // Follow MusicCore: play / pause, volume, seeks.
  useEffect(() => {
    if (ready) send(want ? "playVideo" : "pauseVideo");
  }, [ready, want, send]);
  useEffect(() => {
    if (!ready) return;
    send("setVolume", [Math.round(snap.volume * 100)]);
    if (snap.volume > 0) send("unMute");
  }, [ready, snap.volume, send]);
  const readyRef = useRef(ready);
  readyRef.current = ready;
  useEffect(() => {
    const restart = (ms: number) => {
      send("seekTo", [ms / 1000, true]);
      if (wantRef.current) send("playVideo");
    };
    const a = mc.on("youtubeSeek", (c) => restart(c.seekMs));
    // The same video again (next in the queue, or played again): no new player, start over.
    const b = mc.on("trackChanged", (e) => {
      if (readyRef.current && e.track?.source === "youtube" && e.track.youtube?.videoId === videoId) restart(0);
    });
    return () => {
      a();
      b();
    };
  }, [mc, send, videoId]);

  return (
    <div className="mc-yt-frame">
      <iframe
        ref={frame}
        src={src}
        title={title}
        allow="autoplay; encrypted-media; picture-in-picture; fullscreen"
        allowFullScreen
        referrerPolicy="strict-origin-when-cross-origin"
      />
    </div>
  );
}
