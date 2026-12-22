import { useCallback, useEffect, useLayoutEffect, useReducer, useRef, useState, type CSSProperties } from "react";
import { coverUrl, currentPosition } from "../api/client";
import type { LyricLine, Lyrics, LyricsSettingsView, LyricsSource, PlayerSnapshot, Track } from "../api/types";
import type { TextKey } from "../i18n";
import { useAction, useMc, useT } from "./context";
import { usePositionResync } from "./hooks";
import { arrowSkip, seekBy, SKIP_MS } from "./seek";
import { Icon } from "./icons";
import { safeThumb } from "./yt";
import { IdentifyDialog } from "./IdentifyDialog";

const SOURCE_KEY: Record<LyricsSource, TextKey> = {
  imported: "srcImported",
  embedded: "srcEmbedded",
  sidecar: "srcSidecar",
  lrclib: "srcLrclib",
  transcribed: "srcTranscribed",
};
/** Sources MusicCore stores itself and can remove (files are never changed). */
const REMOVABLE: LyricsSource[] = ["imported", "lrclib", "transcribed"];
const STEP_MS = 250;

/** Index of the line being sung: the last one whose start (plus offset) has passed. */
export function activeLine(lines: LyricLine[], posMs: number, offsetMs: number): number {
  let lo = 0;
  let hi = lines.length - 1;
  let found = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    const t = (lines[mid].timeMs ?? 0) + offsetMs;
    if (t <= posMs) {
      found = mid;
      lo = mid + 1;
    } else hi = mid - 1;
  }
  return found;
}

/** Text from a lyrics file: UTF-8, else Windows-1252 (old .lrc files). */
async function readTextFile(f: File): Promise<string> {
  const buf = await f.arrayBuffer();
  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(buf);
  } catch {
    return new TextDecoder("windows-1252").decode(buf);
  }
}

/** Ticks every 150 ms while playing and visible: smooth highlighting, no work when paused. */
function useLivePosition(snap: PlayerSnapshot | null): number {
  const [, tick] = useReducer((x: number) => x + 1, 0);
  const playing = snap?.status === "playing";
  useEffect(() => {
    if (!playing) return;
    const id = window.setInterval(() => document.visibilityState === "visible" && tick(), 150);
    return () => window.clearInterval(id);
  }, [playing]);
  return snap ? currentPosition(snap) : 0;
}

type Busy = null | "load" | "search" | "transcribe";

/** Full-panel lyrics for the current song, synced line by line when timings exist. */
export function LyricsView({ snap, onClose }: { snap: PlayerSnapshot | null; onClose: () => void }) {
  const t = useT();
  const { mc, toast } = useMc();
  // Lyrics must follow the sound exactly: check the real position regularly.
  usePositionResync(mc, snap);
  const act = useAction();
  const snapRef = useRef(snap);
  snapRef.current = snap;
  const playing = snap?.status === "playing";
  const track = snap?.track ?? null;
  const [lyrics, setLyrics] = useState<Lyrics | null>(null);
  const [busy, setBusy] = useState<Busy>("load");
  const [note, setNote] = useState<string | null>(null);
  const [pasting, setPasting] = useState(false);
  const [pasteText, setPasteText] = useState("");
  const [identify, setIdentify] = useState<Track | null>(null);
  const [settings, setSettings] = useState<LyricsSettingsView | null>(null);
  const [full, setFull] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const scroller = useRef<HTMLDivElement>(null);
  const fileInput = useRef<HTMLInputElement>(null);
  const userScrollAt = useRef(0);
  const pos = useLivePosition(snap);
  const trackId = track?.id ?? null;

  useEffect(() => {
    mc.getLyricsSettings().then(setSettings, () => {});
  }, [mc]);

  const run = useCallback(
    async (kind: Busy, p: Promise<Lyrics | null>) => {
      setBusy(kind);
      setNote(null);
      try {
        setLyrics(await p);
      } catch (e) {
        setNote(kind === "load" || kind === "search" ? t("lyricsOffline") : String(e));
        if (kind !== "load" && kind !== "search") toast(String(e));
      } finally {
        setBusy(null);
      }
    },
    [t, toast],
  );

  // New song → new lyrics. Stale answers for an earlier song are dropped.
  useEffect(() => {
    setLyrics(null);
    setPasting(false);
    if (trackId == null) {
      setBusy(null);
      return;
    }
    let alive = true;
    setBusy("load");
    setNote(null);
    mc.getLyrics(trackId).then(
      (l) => alive && (setLyrics(l), setBusy(null)),
      () => alive && (setNote(t("lyricsOffline")), setBusy(null)),
    );
    return () => {
      alive = false;
    };
  }, [mc, trackId, t]);

  useEffect(() => {
    const panel = root.current?.closest(".mc");
    panel?.classList.toggle("mc-full", full);
    return () => panel?.classList.remove("mc-full");
  }, [full]);

  // Close with Escape (in fullscreen the browser leaves fullscreen first).
  useEffect(() => {
    const k = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !document.fullscreenElement && !identify) onClose();
      else if (!identify) arrowSkip(e, mc, snapRef.current);
    };
    const fs = () => setFull(!!document.fullscreenElement && document.fullscreenElement === root.current?.closest(".mc"));
    window.addEventListener("keydown", k);
    document.addEventListener("fullscreenchange", fs);
    return () => {
      window.removeEventListener("keydown", k);
      document.removeEventListener("fullscreenchange", fs);
    };
  }, [onClose, identify]);

  const synced = !!lyrics?.synced;
  const offset = lyrics?.offsetMs ?? 0;
  const active = synced && lyrics ? activeLine(lyrics.lines, pos, offset) : -1;

  // Keep the sung line in the middle, unless the user scrolled in the last 4 s.
  useLayoutEffect(() => {
    const box = scroller.current;
    if (!box || active < 0 || Date.now() - userScrollAt.current < 4000) return;
    const el = box.querySelector<HTMLElement>(`[data-i="${active}"]`);
    if (!el) return;
    const top = el.offsetTop - box.clientHeight / 2 + el.clientHeight / 2;
    box.scrollTo({ top, behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" });
  }, [active, lyrics]);

  const setOffset = (ms: number) => {
    if (!lyrics || trackId == null) return;
    setLyrics({ ...lyrics, offsetMs: ms });
    mc.setLyricsOffset(trackId, ms).catch((e) => toast(String(e)));
  };

  const toggleFull = () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    // The whole panel goes fullscreen, so the player bar stays usable.
    else (root.current?.closest(".mc") as HTMLElement | null)?.requestFullscreen?.().catch(() => {});
  };

  const importFile = async (f: File | undefined) => {
    if (!f || trackId == null) return;
    run("load", readTextFile(f).then((text) => mc.importLyrics(trackId, text)));
  };

  const canTranscribe = !!settings?.transcriptionSupported && !!settings.whisperEnabled;

  return (
    <div ref={root} className="mc-lyrics" role="dialog" aria-label={t("lyrics")}>
      {track && (
        <div
          className="mc-lyrics-bg"
          style={{ "--mc-cover": `url("${track.youtube ? safeThumb(track.youtube.thumb) : coverUrl(track.id)}")` } as CSSProperties}
        />
      )}
      <div className="mc-lyrics-top">
        <button className="mc-icon-btn" onClick={onClose} aria-label={t("close")} title={t("close")}>
          <Icon name="back" />
        </button>
        <div className="mc-lyrics-title">
          <div className="mc-ellipsis">{track?.title ?? t("nothingPlaying")}</div>
          <div className="mc-muted mc-ellipsis">{track?.artist}</div>
        </div>
        {lyrics && lyrics.available.length > 1 ? (
          <select
            className="mc-select"
            aria-label={t("lyricsSource")}
            value={lyrics.source}
            onChange={(e) => trackId != null && run("load", mc.setLyricsSource(trackId, e.target.value as LyricsSource))}
          >
            {lyrics.available.map((s) => (
              <option key={s} value={s}>
                {t(SOURCE_KEY[s])}
              </option>
            ))}
          </select>
        ) : (
          lyrics && <span className="mc-chip">{t(SOURCE_KEY[lyrics.source])}</span>
        )}
        <div className="mc-lyrics-play">
          <button className="mc-icon-btn" disabled={!track} onClick={() => act(seekBy(mc, snap, -SKIP_MS))} aria-label={t("back5")} title={t("back5")}>
            <Icon name="back5" size={22} />
          </button>
          <button
            className="mc-icon-btn"
            disabled={!snap?.queueLength}
            onClick={() => act(mc.toggle())}
            aria-label={playing ? t("pause") : t("play")}
            title={playing ? t("pause") : t("play")}
          >
            <Icon name={playing ? "pause" : "play"} size={22} />
          </button>
          <button className="mc-icon-btn" disabled={!track} onClick={() => act(seekBy(mc, snap, SKIP_MS))} aria-label={t("fwd5")} title={t("fwd5")}>
            <Icon name="fwd5" size={22} />
          </button>
        </div>
        <button className="mc-icon-btn" onClick={toggleFull} aria-label={t("fullscreen")} title={t("fullscreen")}>
          <Icon name={full ? "fullscreenExit" : "fullscreen"} />
        </button>
      </div>

      <div
        ref={scroller}
        className={"mc-lyrics-body" + (synced ? " synced" : "")}
        onWheel={() => (userScrollAt.current = Date.now())}
        onTouchMove={() => (userScrollAt.current = Date.now())}
      >
        {busy && busy !== "transcribe" && !lyrics && <p className="mc-lyrics-msg mc-busy">{t("lyricsLoading")}</p>}
        {busy === "transcribe" && (
          <p className="mc-lyrics-msg mc-busy">
            {t("transcribing")}{" "}
            <button className="mc-btn" onClick={() => mc.cancelTranscription()}>
              {t("cancel")}
            </button>
          </p>
        )}
        {!busy && !lyrics && track && <p className="mc-lyrics-msg">{t("noLyrics")}</p>}
        {lyrics?.instrumental && lyrics.lines.length === 0 && <p className="mc-lyrics-msg">{t("instrumental")}</p>}
        {note && <p className="mc-lyrics-msg mc-muted">{note}</p>}
        {lyrics && lyrics.lines.length > 0 && (
          <div className="mc-lyrics-lines">
            {lyrics.lines.map((l, i) =>
              synced ? (
                <button
                  key={i}
                  data-i={i}
                  className={"mc-lyric" + (i === active ? " now" : i < active ? " past" : "") + (l.text ? "" : " gap")}
                  onClick={() => l.timeMs != null && mc.seek(Math.max(0, l.timeMs + offset))}
                >
                  {l.text || "♪"}
                </button>
              ) : (
                <p key={i} className={"mc-lyric plain" + (l.text ? "" : " gap")}>
                  {l.text || " "}
                </p>
              ),
            )}
          </div>
        )}
        {pasting && trackId != null && (
          <form
            className="mc-paste"
            onSubmit={(e) => {
              e.preventDefault();
              run("load", mc.importLyrics(trackId, pasteText));
              setPasting(false);
              setPasteText("");
            }}
          >
            <textarea autoFocus rows={10} placeholder={t("pasteHint")} value={pasteText} onChange={(e) => setPasteText(e.target.value)} />
            <div className="mc-row-inline">
              <button className="mc-btn mc-primary" type="submit" disabled={!pasteText.trim()}>
                {t("save")}
              </button>
              <button className="mc-btn" type="button" onClick={() => setPasting(false)}>
                {t("cancel")}
              </button>
            </div>
          </form>
        )}
      </div>

      {track && (
        <div className="mc-lyrics-tools">
          {synced && (
            <div className="mc-offset" title={t("offsetReset")}>
              <button className="mc-icon-btn" aria-label={t("earlier")} title={t("earlier")} onClick={() => setOffset(offset - STEP_MS)}>
                −
              </button>
              <button className="mc-offset-val" onClick={() => setOffset(0)} aria-label={t("offsetReset")}>
                {(offset > 0 ? "+" : "") + (offset / 1000).toFixed(2)} s
              </button>
              <button className="mc-icon-btn" aria-label={t("later")} title={t("later")} onClick={() => setOffset(offset + STEP_MS)}>
                +
              </button>
            </div>
          )}
          {!synced && lyrics && <span className="mc-muted">{t("notSynced")}</span>}
          <span className="mc-spacer" />
          <button className="mc-btn" disabled={!!busy || settings?.online === false} onClick={() => run("search", mc.refreshLyrics(track.id))}>
            <Icon name="search" size={16} /> {t("searchOnline")}
          </button>
          <button className="mc-btn" disabled={!!busy} onClick={() => fileInput.current?.click()}>
            <Icon name="file" size={16} /> {t("importFile")}
          </button>
          <button className="mc-btn" disabled={!!busy} onClick={() => setPasting((p) => !p)}>
            {t("pasteLyrics")}
          </button>
          {!track.youtube && (
            <button className="mc-btn" disabled={!!busy} onClick={() => setIdentify(track)}>
              <Icon name="fingerprint" size={16} /> {t("identify")}
            </button>
          )}
          {canTranscribe && !track.youtube && (
            <button className="mc-btn" disabled={!!busy} onClick={() => run("transcribe", mc.transcribeLyrics(track.id))}>
              {t("transcribe")}
            </button>
          )}
          {lyrics && REMOVABLE.includes(lyrics.source) && lyrics.lines.length > 0 && (
            <button
              className="mc-icon-btn"
              disabled={!!busy}
              aria-label={t("removeLyrics")}
              title={t("removeLyrics")}
              onClick={() => run("load", mc.removeLyrics(track.id, lyrics.source))}
            >
              <Icon name="trash" size={18} />
            </button>
          )}
          <input
            ref={fileInput}
            type="file"
            accept=".lrc,.txt,text/plain"
            hidden
            onChange={(e) => {
              importFile(e.target.files?.[0]);
              e.target.value = "";
            }}
          />
        </div>
      )}
      {identify && (
        <IdentifyDialog
          track={identify}
          onClose={() => setIdentify(null)}
          onApplied={(nt) => run("load", mc.getLyrics(nt.id))}
        />
      )}
    </div>
  );
}
