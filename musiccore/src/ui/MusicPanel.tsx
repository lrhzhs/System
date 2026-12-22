import type React from "react";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { getMusicCore, type MusicCore } from "../api/client";
import type { Track } from "../api/types";
import { getLanguage, setLanguage, translate, type Lang, type TextKey } from "../i18n";
import { MusicCtx, type Ctx } from "./context";
import { usePlayer } from "./hooks";
import { Icon, type IconName } from "./icons";
import { DevicesView } from "./DevicesView";
import { HomeView } from "./HomeView";
import { IdentifyDialog } from "./IdentifyDialog";
import { LibraryView, type LibraryMode } from "./LibraryView";
import { LyricsView } from "./LyricsView";
import { MatchDialog } from "./MatchDialog";
import { MenuCtx, MenuLayer } from "./Menu";
import { NowPlayingBar } from "./NowPlayingBar";
import { NowPlayingView } from "./NowPlayingView";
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

type Tab = "home" | LibraryMode | "playlists" | "youtube" | "queue" | "devices" | "settings";
const LIB_TABS: { id: LibraryMode; key: TextKey }[] = [
  { id: "songs", key: "songs" },
  { id: "albums", key: "albums" },
  { id: "artists", key: "artists" },
];
/** Phone layout: bottom navigation. Settings sits in the top bar. */
const PHONE_NAV: { id: Tab | "library"; key: TextKey; icon: IconName }[] = [
  { id: "home", key: "home", icon: "home" },
  { id: "library", key: "library", icon: "library" },
  { id: "playlists", key: "playlists", icon: "playlist" },
  { id: "youtube", key: "youtube", icon: "youtube" },
  { id: "queue", key: "navQueue", icon: "queue" },
];
/** Below this width (px) the panel uses the phone layout. */
const NARROW = 640;

/** True while the element is narrower than `NARROW` (follows the panel, not the window). */
function useNarrow(el: React.RefObject<HTMLElement | null>): boolean {
  const [narrow, setNarrow] = useState(() => typeof window !== "undefined" && window.innerWidth < NARROW);
  useEffect(() => {
    const node = el.current;
    if (!node || typeof ResizeObserver === "undefined") return;
    const ro = new ResizeObserver(([e]) => setNarrow(e.contentRect.width < NARROW));
    ro.observe(node);
    return () => ro.disconnect();
  }, [el]);
  return narrow;
}

const isLibTab = (t: Tab): t is LibraryMode => t === "songs" || t === "albums" || t === "artists";

const TABS: { id: Tab; key: TextKey }[] = [
  { id: "home", key: "home" },
  { id: "songs", key: "songs" },
  { id: "albums", key: "albums" },
  { id: "artists", key: "artists" },
  { id: "playlists", key: "playlists" },
  { id: "youtube", key: "youtube" },
  { id: "queue", key: "queue" },
  { id: "devices", key: "devices" },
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
  const [tab, setTab] = useState<Tab>("home");
  const [libTab, setLibTab] = useState<LibraryMode>("songs");
  const rootRef = useRef<HTMLDivElement>(null);
  const narrow = useNarrow(rootRef);
  const go = useCallback((x: Tab) => {
    if (isLibTab(x)) setLibTab(x);
    setTab(x);
  }, []);
  const [libraryVersion, setLibraryVersion] = useState(0);
  const [toasts, setToasts] = useState<{ id: number; text: string }[]>([]);
  const [menu, setMenu] = useState<{ track: Track; rect: DOMRect } | null>(null);
  const [lyricsOpen, setLyricsOpen] = useState(false);
  const [nowOpen, setNowOpen] = useState(false);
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
        <div ref={rootRef} className={"mc " + (narrow ? "mc-phone " : "") + className} translate="no" lang={lang}>
          {lyricsOpen ? (
            <LyricsView snap={snap} onClose={() => setLyricsOpen(false)} />
          ) : nowOpen ? (
            <NowPlayingView
              snap={snap}
              onClose={() => setNowOpen(false)}
              onOpenQueue={() => (setNowOpen(false), go("queue"))}
              onOpenLyrics={() => setLyricsOpen(true)}
              onOpenDevices={() => (setNowOpen(false), go("devices"))}
            />
          ) : (
            <>
              {narrow ? (
                <header className="mc-phone-head">
                  {isLibTab(tab) ? (
                    <nav className="mc-tabs mc-subtabs" role="tablist">
                      {LIB_TABS.map((x) => (
                        <button key={x.id} role="tab" aria-selected={tab === x.id} className={tab === x.id ? "on" : ""} onClick={() => go(x.id)}>
                          {translate(lang, x.key)}
                        </button>
                      ))}
                    </nav>
                  ) : (
                    <h2 className="mc-phone-title">{translate(lang, TABS.find((x) => x.id === tab)!.key)}</h2>
                  )}
                  <button
                    className={"mc-icon-btn" + (tab === "devices" ? " on" : "")}
                    aria-label={translate(lang, "devices")}
                    title={translate(lang, "devices")}
                    onClick={() => go("devices")}
                  >
                    <Icon name="devices" size={22} />
                  </button>
                  <button
                    className={"mc-icon-btn" + (tab === "settings" ? " on" : "")}
                    aria-label={translate(lang, "settings")}
                    title={translate(lang, "settings")}
                    onClick={() => go("settings")}
                  >
                    <Icon name="settings" size={22} />
                  </button>
                </header>
              ) : (
                <nav className="mc-tabs" role="tablist">
                  {TABS.map((x) => (
                    <button key={x.id} role="tab" aria-selected={tab === x.id} className={tab === x.id ? "on" : ""} onClick={() => go(x.id)}>
                      {translate(lang, x.key)}
                      {x.id === "queue" && snap?.queueLength ? <span className="mc-badge">{snap.queueLength}</span> : null}
                    </button>
                  ))}
                </nav>
              )}
              <main className="mc-main">
                {tab === "home" && <HomeView currentTrackId={currentId} onOpenLibrary={() => go(libTab)} />}
                {(tab === "songs" || tab === "albums" || tab === "artists") && <LibraryView mode={tab} currentTrackId={currentId} />}
                {tab === "playlists" && <PlaylistsView currentTrackId={currentId} />}
                {tab === "youtube" && <YouTubeView currentTrackId={currentId} />}
                {tab === "queue" && <QueueView snap={snap} />}
                {tab === "devices" && <DevicesView />}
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
          {/* The now-playing screen has all the controls itself. */}
          {!(nowOpen && !lyricsOpen) && (
            <NowPlayingBar snap={snap} onOpenNowPlaying={() => (setLyricsOpen(false), setNowOpen(true))} onOpenLyrics={() => setLyricsOpen((o) => !o)} />
          )}
          {/* On phones the now-playing screen takes the whole screen. */}
          {narrow && !(nowOpen && !lyricsOpen) && (
            <nav className="mc-bnav" aria-label={translate(lang, "library")}>
              {PHONE_NAV.map((x) => {
                const on = x.id === "library" ? isLibTab(tab) : tab === x.id;
                return (
                  <button
                    key={x.id}
                    className={on ? "on" : ""}
                    aria-current={on ? "page" : undefined}
                    onClick={() => {
                      setLyricsOpen(false);
                      setNowOpen(false);
                      go(x.id === "library" ? libTab : x.id);
                    }}
                  >
                    <span className="mc-bnav-ico">
                      <Icon name={x.icon} size={22} />
                      {x.id === "queue" && snap?.queueLength ? <span className="mc-bnav-dot">{snap.queueLength > 999 ? "999+" : snap.queueLength}</span> : null}
                    </span>
                    <span className="mc-bnav-label">{translate(lang, x.key)}</span>
                  </button>
                );
              })}
            </nav>
          )}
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
