import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { getMusicCore, type MusicCore } from "../api/client";
import type { Track } from "../api/types";
import { getLanguage, setLanguage, translate, type Lang, type TextKey } from "../i18n";
import { MusicCtx, type Ctx } from "./context";
import { usePlayer } from "./hooks";
import { IdentifyDialog } from "./IdentifyDialog";
import { LibraryView, type LibraryMode } from "./LibraryView";
import { LyricsView } from "./LyricsView";
import { MatchDialog } from "./MatchDialog";
import { MenuCtx, MenuLayer } from "./Menu";
import { NowPlayingBar } from "./NowPlayingBar";
import { PlaylistsView } from "./PlaylistsView";
import { QueueView } from "./QueueView";
import { SettingsView } from "./SettingsView";
import { YouTubeDock } from "./YouTubeDock";
import { YouTubeView } from "./YouTubeView";
import { errorText } from "./yt";

export interface MusicPanelProps {
  /** Client to use; defaults to the window-wide instance. */
  client?: MusicCore;
  /** Host language. When set, MusicCore follows it and hides its own language switch. */
  lang?: Lang;
  className?: string;
  /**
   * Show the YouTube player inside the panel (default). Pass false only when the host
   * mounts its own <YouTubeDock> elsewhere, so videos keep playing while the panel is hidden.
   */
  youtubeDock?: boolean;
}

type Tab = LibraryMode | "playlists" | "youtube" | "queue" | "settings";
const TABS: { id: Tab; key: TextKey }[] = [
  { id: "songs", key: "songs" },
  { id: "albums", key: "albums" },
  { id: "artists", key: "artists" },
  { id: "playlists", key: "playlists" },
  { id: "youtube", key: "youtube" },
  { id: "queue", key: "queue" },
  { id: "settings", key: "settings" },
];

/**
 * The whole MusicCore UI: library, playlists, queue, settings and the player bar.
 * `translate="no"` keeps host page translators (FocusForest's i18n observer) out.
 */
export function MusicPanel({ client, lang: hostLang, className = "", youtubeDock = true }: MusicPanelProps) {
  const mc = useMemo(() => client ?? getMusicCore(), [client]);
  const [ownLang, setOwnLang] = useState<Lang>(getLanguage);
  const lang = hostLang ?? ownLang;
  const [tab, setTab] = useState<Tab>("songs");
  const [libraryVersion, setLibraryVersion] = useState(0);
  const [toasts, setToasts] = useState<{ id: number; text: string }[]>([]);
  const [menu, setMenu] = useState<{ track: Track; rect: DOMRect } | null>(null);
  const [lyricsOpen, setLyricsOpen] = useState(false);
  const [identifyFor, setIdentifyFor] = useState<Track | null>(null);
  const [matchFor, setMatchFor] = useState<Track | null>(null);
  const toastId = useRef(0);
  const snap = usePlayer(mc);

  const toast = useCallback((text: string) => {
    const id = ++toastId.current;
    setToasts((ts) => [...ts.slice(-2), { id, text }]);
    window.setTimeout(() => setToasts((ts) => ts.filter((x) => x.id !== id)), 4000);
  }, []);
  const bumpLibrary = useCallback(() => setLibraryVersion((v) => v + 1), []);

  useEffect(() => {
    const tr = (k: TextKey, v?: Record<string, string | number>) => translate(lang, k, v);
    const a = mc.on("error", (e) => {
      const text = errorText(tr, e.message);
      toast(text !== e.message ? (e.track ? e.track.title + ": " : "") + text : tr("error") + ": " + (e.track ? e.track.title + " – " : "") + e.message);
    });
    const b = mc.on("scanDone", () => bumpLibrary());
    // Playlists, favorites or names may have come from another device.
    const c = mc.on("sync", (s) => !s.running && bumpLibrary());
    return () => {
      a();
      b();
      c();
    };
  }, [mc, lang, toast, bumpLibrary]);

  const ctx: Ctx = useMemo(() => ({ mc, lang, toast, libraryVersion, bumpLibrary }), [mc, lang, toast, libraryVersion, bumpLibrary]);
  const openMenu = useCallback((track: Track, anchor: HTMLElement) => setMenu({ track, rect: anchor.getBoundingClientRect() }), []);
  const currentId = snap?.track?.id ?? null;

  return (
    <MusicCtx.Provider value={ctx}>
      <MenuCtx.Provider value={openMenu}>
        <div className={"mc " + className} translate="no" lang={lang}>
          {lyricsOpen ? (
            <LyricsView snap={snap} onClose={() => setLyricsOpen(false)} />
          ) : (
            <>
              <nav className="mc-tabs" role="tablist">
                {TABS.map((x) => (
                  <button key={x.id} role="tab" aria-selected={tab === x.id} className={tab === x.id ? "on" : ""} onClick={() => setTab(x.id)}>
                    {translate(lang, x.key)}
                    {x.id === "queue" && snap?.queueLength ? <span className="mc-badge">{snap.queueLength}</span> : null}
                  </button>
                ))}
              </nav>
              <main className="mc-main">
                {(tab === "songs" || tab === "albums" || tab === "artists") && <LibraryView mode={tab} currentTrackId={currentId} />}
                {tab === "playlists" && <PlaylistsView currentTrackId={currentId} />}
                {tab === "youtube" && <YouTubeView currentTrackId={currentId} />}
                {tab === "queue" && <QueueView snap={snap} />}
                {tab === "settings" && (
                  <SettingsView
                    snap={snap}
                    langControlled={hostLang != null}
                    onLang={(l) => {
                      setLanguage(l);
                      setOwnLang(l);
                    }}
                  />
                )}
              </main>
            </>
          )}
          {youtubeDock && <YouTubeDock client={mc} lang={lang} />}
          <NowPlayingBar snap={snap} onOpenQueue={() => setTab("queue")} onOpenLyrics={() => setLyricsOpen((o) => !o)} />
          <MenuLayer state={menu} close={() => setMenu(null)} onIdentify={setIdentifyFor} onMatch={setMatchFor} />
          {identifyFor && <IdentifyDialog track={identifyFor} onClose={() => setIdentifyFor(null)} />}
          {matchFor && <MatchDialog track={matchFor} onClose={() => setMatchFor(null)} />}
          <div className="mc-toasts" aria-live="polite">
            {toasts.map((x) => (
              <div key={x.id} className="mc-toast">
                {x.text}
              </div>
            ))}
          </div>
        </div>
      </MenuCtx.Provider>
    </MusicCtx.Provider>
  );
}
