import {
  useEffect,
  useRef,
  useState,
  type MouseEvent,
  type ReactNode,
} from "react";
import { coverUrl } from "../api/client";
import type { Playlist, PlayerSnapshot, Repeat, Track } from "../api/types";
import type { TextKey } from "../i18n";
import { tintStyle, useCoverTint } from "./color";
import { useAction, useMc, useT } from "./context";
import { useDebounced, usePositionResync } from "./hooks";
import { Icon, type IconName } from "./icons";
import { useMenu } from "./Menu";
import { SeekBar } from "./NowPlayingBar";
import { arrowSkip, seekBy, SKIP_MS } from "./seek";
import { EqSection, SleepSection } from "./SettingsView";
import { swipeStyle, useSwipe, useSwipeEnabled } from "./swipe";
import { SourceChips } from "./TrackRow";
import { safeThumb } from "./yt";

/** Big cover: the large version, else the thumbnail, else a note. */
function BigCover({ track }: { track: Track | null }) {
  const sources = !track
    ? []
    : track.youtube
      ? [safeThumb(track.youtube.thumb)].filter(Boolean)
      : track.id >= 0
        ? [coverUrl(track.id, true), coverUrl(track.id)]
        : [];
  const [failed, setFailed] = useState(0);
  useEffect(() => setFailed(0), [track?.id]);
  const src = sources[failed] ?? null;
  return src ? (
    <img
      key={src}
      src={src}
      alt=""
      draggable={false}
      referrerPolicy="no-referrer"
      onError={() => setFailed((n) => n + 1)}
    />
  ) : (
    <span className="mc-np-cover-empty">
      <Icon name="note" size={96} />
    </span>
  );
}

const REPEATS: {
  id: Repeat;
  label: "repeatOffShort" | "repeatAllShort" | "repeatOneShort";
  hint: "repeatOff" | "repeatAll" | "repeatOne";
}[] = [
  { id: "off", label: "repeatOffShort", hint: "repeatOff" },
  { id: "all", label: "repeatAllShort", hint: "repeatAll" },
  { id: "one", label: "repeatOneShort", hint: "repeatOne" },
];

const HINT_KEY = "musiccore.swipeHintSeen";
const hintSeen = () => {
  try {
    return localStorage.getItem(HINT_KEY) === "1";
  } catch {
    return true;
  }
};
const markHintSeen = () => {
  try {
    localStorage.setItem(HINT_KEY, "1");
  } catch {
    /* ignore */
  }
};

type SheetId = "playlist" | "sleep" | "eq";

const SHEET_TITLES: Record<SheetId, TextKey> = {
  playlist: "addToPlaylist",
  sleep: "sleepTimer",
  eq: "equalizer",
};

interface Action {
  id: string;
  icon: IconName;
  label: string;
  on?: boolean;
  disabled?: boolean;
  title?: string;
  onClick: (e: MouseEvent<HTMLButtonElement>) => void;
}

/**
 * Full "now playing" screen: big cover, title, seek bar, controls, repeat in plain words and
 * a grid of buttons (a symbol with a word underneath). Swipe the cover left or right to
 * change the song, down to close.
 */
export function NowPlayingView({
  snap,
  onClose,
  onOpenQueue,
  onOpenLyrics,
  onOpenDevices,
}: {
  snap: PlayerSnapshot | null;
  onClose: () => void;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
  onOpenDevices: () => void;
}) {
  const t = useT();
  const { mc, bumpLibrary } = useMc();
  usePositionResync(mc, snap);
  const run = useAction();
  const openMenu = useMenu();
  const track = snap?.track ?? null;
  const playing = snap?.status === "playing";
  const repeat = snap?.repeat ?? "off";
  const shuffle = !!snap?.shuffle;
  const can = !!snap?.queueLength;
  const local = !!track && !track.youtube && track.id >= 0;
  const [sheet, setSheet] = useState<SheetId | null>(null);

  // The snapshot only changes with the player, so keep the heart's state here.
  const [fav, setFav] = useState<{ id: number; on: boolean } | null>(null);
  const favorite = track
    ? fav && fav.id === track.id
      ? fav.on
      : track.favorite
    : false;

  const [vol, setVol] = useState(snap?.volume ?? 0.8);
  const pushVol = useDebounced((v: number) => run(mc.setVolume(v)), 80);
  useEffect(() => {
    if (snap) setVol(snap.volume);
  }, [snap?.volume]); // eslint-disable-line react-hooks/exhaustive-deps

  // Swipes: on the cover, and on the title (videos have no cover here).
  const swipeOn = useSwipeEnabled();
  const [hint, setHint] = useState(() => !hintSeen());
  const hideHint = () => {
    setHint(false);
    markHintSeen();
  };
  const gesture = (fn: () => void) => () => {
    hideHint();
    fn();
  };
  const gestures = {
    left: can ? gesture(() => run(mc.next())) : undefined,
    right: can ? gesture(() => run(mc.previous())) : undefined,
    down: gesture(onClose),
  };
  const coverRef = useRef<HTMLDivElement>(null);
  const infoRef = useRef<HTMLDivElement>(null);
  const headRef = useRef<HTMLElement>(null);
  const coverSwipe = useSwipe(coverRef, gestures, swipeOn);
  const infoSwipe = useSwipe(infoRef, gestures, swipeOn);
  const headSwipe = useSwipe(headRef, { down: onClose }, swipeOn);
  const pull = Math.max(coverSwipe.y, infoSwipe.y, headSwipe.y, 0);
  const slide = { ...(track?.youtube ? infoSwipe : coverSwipe), y: 0 };

  const snapRef = useRef(snap);
  snapRef.current = snap;
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      // A menu or dialog on top handles its own keys.
      if (document.querySelector(".mc-menu-backdrop, .mc-modal-backdrop"))
        return;
      if (e.key === "Escape") {
        if (sheet) setSheet(null);
        else onClose();
        return;
      }
      if (!sheet && arrowSkip(e, mc, snapRef.current)) return;
      const el = e.target as HTMLElement | null;
      if (
        e.key === " " &&
        !sheet &&
        !el?.closest("input, textarea, select, button")
      ) {
        e.preventDefault();
        if (can) run(mc.toggle());
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose, sheet, can, mc, run]);

  // Close the playlist sheet when the next song is a video.
  useEffect(() => {
    if (sheet === "playlist" && !local) setSheet(null);
  }, [sheet, local]);

  const bg = local
    ? coverUrl(track!.id)
    : track?.youtube
      ? safeThumb(track.youtube.thumb)
      : "";
  const sleep = useSleepLabel(snap);
  // Buttons and background take the colour of the cover.
  const tint = useCoverTint(track);

  const actions: Action[] = [
    {
      id: "shuffle",
      icon: "shuffle",
      label: t(shuffle ? "actShuffleOn" : "actShuffleOff"),
      title: t("shuffle"),
      on: shuffle,
      onClick: () => run(mc.setShuffle(!shuffle)),
    },
    {
      id: "fav",
      icon: favorite ? "heart" : "heartOutline",
      label: t("favorite"),
      title: t(favorite ? "unfavorite" : "favorite"),
      on: favorite,
      disabled: !local,
      onClick: () => {
        if (!track) return;
        const on = !favorite;
        setFav({ id: track.id, on });
        run(mc.setFavorite(track.id, on).then(bumpLibrary));
      },
    },
    {
      id: "playlist",
      icon: "playlistAdd",
      label: t("actPlaylist"),
      title: t("addToPlaylist"),
      disabled: !local,
      onClick: () => setSheet("playlist"),
    },
    {
      id: "sleep",
      icon: "moon",
      label: sleep ?? t("sleepTimer"),
      title: t("sleepTimer"),
      on: !!snap?.sleep,
      onClick: () => setSheet("sleep"),
    },
    {
      id: "eq",
      icon: "tune",
      label: t("equalizer"),
      on: !!snap?.eq.enabled,
      onClick: () => setSheet("eq"),
    },
    {
      id: "lyrics",
      icon: "lyrics",
      label: t("lyrics"),
      disabled: !track,
      onClick: onOpenLyrics,
    },
    {
      id: "queue",
      icon: "queue",
      label: t("actQueue"),
      title: t("queue"),
      onClick: onOpenQueue,
    },
    {
      id: "more",
      icon: "more",
      label: t("more"),
      title: t("moreActions"),
      disabled: !track,
      onClick: (e) => track && openMenu(track, e.currentTarget),
    },
  ];

  return (
    <section
      className={"mc-np" + (tint ? " tinted" : "")}
      aria-label={t("nowPlaying")}
      style={{
        ...tintStyle(tint),
        ...(pull ? { transform: `translateY(${pull}px)`, opacity: Math.max(0.4, 1 - pull / 500) } : null),
      }}
    >
      {bg && (
        <div
          className="mc-np-bg"
          style={{ backgroundImage: `url("${bg}")` }}
          aria-hidden="true"
        />
      )}
      <header
        className={"mc-np-head" + (swipeOn ? " swipe" : "")}
        ref={headRef}
      >
        <button
          className="mc-icon-btn"
          aria-label={t("close")}
          title={t("close")}
          onClick={onClose}
        >
          <Icon name="chevronDown" size={26} />
        </button>
        <span className="mc-np-head-title">{t("nowPlaying")}</span>
        <button
          className={"mc-icon-btn mc-np-sleep" + (snap?.sleep ? " on" : "")}
          aria-label={t("sleepTimer")}
          title={sleep ? `${t("sleepTimer")}: ${sleep}` : t("sleepTimer")}
          onClick={() => setSheet("sleep")}
        >
          <Icon name="moon" size={22} />
          {sleep && <span className="mc-np-sleep-left">{sleep}</span>}
        </button>
        <button
          className="mc-icon-btn"
          aria-label={t("devices")}
          title={t("devices")}
          onClick={onOpenDevices}
        >
          <Icon name="devices" size={22} />
        </button>
      </header>

      <div className="mc-np-body">
        {/* YouTube videos show in the official player below instead. */}
        {!track?.youtube && (
          <div className="mc-np-cover-slot">
            <div
              ref={coverRef}
              className={"mc-np-cover" + (swipeOn ? " swipe" : "")}
              style={swipeStyle(slide)}
            >
              <BigCover track={track} />
            </div>
            {swipeOn && hint && can && (
              <div className="mc-np-hint">
                <Icon name="swipe" size={18} />
                <span>{t("swipeHint")}</span>
                <button
                  className="mc-icon-btn"
                  aria-label={t("close")}
                  title={t("close")}
                  onClick={hideHint}
                >
                  <Icon name="close" size={14} />
                </button>
              </div>
            )}
          </div>
        )}

        <div className="mc-np-side">
          <div
            ref={infoRef}
            className={"mc-np-info" + (swipeOn ? " swipe" : "")}
            style={track?.youtube ? swipeStyle(slide, true) : undefined}
          >
            <h2 className="mc-np-title">
              {track ? track.title : t("nothingPlaying")}
            </h2>
            {track && (
              <p className="mc-np-sub">
                <SourceChips track={track} />
                <span className="mc-ellipsis">
                  {track.artist || t("unknownArtist")}
                  {track.album ? " · " + track.album : ""}
                </span>
              </p>
            )}
          </div>

          <SeekBar snap={snap} className="mc-np-seek" />

          <div className="mc-np-controls">
            <button
              className="mc-icon-btn mc-np-skip5"
              aria-label={t("back5")}
              title={t("back5")}
              disabled={!track}
              onClick={() => run(seekBy(mc, snap, -SKIP_MS))}
            >
              <Icon name="back5" size={28} />
            </button>
            <button
              className="mc-icon-btn mc-np-skip"
              aria-label={t("previous")}
              title={t("previous")}
              disabled={!can}
              onClick={() => run(mc.previous())}
            >
              <Icon name="prev" size={34} />
            </button>
            <button
              className="mc-play mc-np-play"
              aria-label={playing ? t("pause") : t("play")}
              title={playing ? t("pause") : t("play")}
              disabled={!can}
              onClick={() => run(mc.toggle())}
            >
              <Icon name={playing ? "pause" : "play"} size={38} />
            </button>
            <button
              className="mc-icon-btn mc-np-skip"
              aria-label={t("next")}
              title={t("next")}
              disabled={!can}
              onClick={() => run(mc.next())}
            >
              <Icon name="next" size={34} />
            </button>
            <button
              className="mc-icon-btn mc-np-skip5"
              aria-label={t("fwd5")}
              title={t("fwd5")}
              disabled={!track}
              onClick={() => run(seekBy(mc, snap, SKIP_MS))}
            >
              <Icon name="fwd5" size={28} />
            </button>
          </div>

          <div
            className="mc-np-repeat"
            role="radiogroup"
            aria-label={t("repeat")}
          >
            <span className="mc-np-repeat-label">
              <Icon
                name={repeat === "one" ? "repeatOne" : "repeat"}
                size={18}
              />
              {t("repeat")}
            </span>
            <div className="mc-seg">
              {REPEATS.map((r) => (
                <button
                  key={r.id}
                  role="radio"
                  aria-checked={repeat === r.id}
                  title={t(r.hint)}
                  className={repeat === r.id ? "on" : ""}
                  onClick={() => run(mc.setRepeat(r.id))}
                >
                  {t(r.label)}
                </button>
              ))}
            </div>
          </div>

          <div className="mc-np-actions">
            {actions.map((a) => (
              <button
                key={a.id}
                className={"mc-np-act" + (a.on ? " on" : "")}
                aria-pressed={a.on}
                title={a.title ?? a.label}
                disabled={a.disabled}
                onClick={a.onClick}
              >
                <span className="mc-np-act-ico">
                  <Icon name={a.icon} size={22} />
                </span>
                <span className="mc-np-act-label">{a.label}</span>
              </button>
            ))}
          </div>

          <div className="mc-np-volume">
            <Icon name="volume" size={18} />
            <input
              type="range"
              min={0}
              max={1}
              step={0.01}
              value={vol}
              aria-label={t("volume")}
              onChange={(e) => {
                const v = Number(e.target.value);
                setVol(v);
                pushVol(v);
              }}
            />
          </div>
        </div>
      </div>

      {sheet && (
        <Sheet label={t(SHEET_TITLES[sheet])} onClose={() => setSheet(null)}>
          {sheet === "playlist" && track && (
            <PlaylistPicker track={track} onDone={() => setSheet(null)} />
          )}
          {sheet === "sleep" && <SleepSection snap={snap} />}
          {sheet === "eq" && <EqSection snap={snap} />}
        </Sheet>
      )}
    </section>
  );
}

/** Remaining sleep time for the button ("23 min", "After song"), or null when off. */
function useSleepLabel(snap: PlayerSnapshot | null): string | null {
  const t = useT();
  const s = snap?.sleep ?? null;
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!s?.endsAt) return;
    setNow(Date.now());
    const id = window.setInterval(() => setNow(Date.now()), 15000);
    return () => window.clearInterval(id);
  }, [s?.endsAt]);
  if (!s) return null;
  if (s.endOfTrack) return t("actSleepEot");
  if (s.endsAt == null) return t("sleepTimer");
  return t("sleepMinutes", {
    n: Math.max(1, Math.ceil((s.endsAt - now) / 60000)),
  });
}

/** Panel that slides up from the bottom of the now-playing screen. */
function Sheet({
  label,
  onClose,
  children,
}: {
  label: string;
  onClose: () => void;
  children: ReactNode;
}) {
  const t = useT();
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    ref.current?.focus();
  }, []);
  return (
    <div className="mc-np-sheet-wrap" onClick={onClose}>
      <div
        ref={ref}
        className="mc-np-sheet mc-settings"
        role="dialog"
        aria-label={label}
        tabIndex={-1}
        onClick={(e) => e.stopPropagation()}
      >
        <button
          className="mc-icon-btn mc-np-sheet-close"
          aria-label={t("close")}
          title={t("close")}
          onClick={onClose}
        >
          <Icon name="close" size={18} />
        </button>
        {children}
      </div>
    </div>
  );
}

/** Pick a playlist (or make a new one) for the current song. */
function PlaylistPicker({
  track,
  onDone,
}: {
  track: Track;
  onDone: () => void;
}) {
  const t = useT();
  const { mc, toast, bumpLibrary } = useMc();
  const run = useAction();
  const [lists, setLists] = useState<Playlist[] | null>(null);
  const [name, setName] = useState("");
  useEffect(() => {
    let alive = true;
    mc.listPlaylists().then(
      (l) => alive && setLists(l),
      (e) => {
        toast(String(e));
        if (alive) setLists([]);
      },
    );
    return () => {
      alive = false;
    };
  }, [mc, toast]);
  const addTo = (p: Playlist) => {
    run(
      mc.addToPlaylist(p.id, [track.id]).then(() => {
        toast(`${track.title} → ${p.name}`);
        bumpLibrary();
      }),
    );
    onDone();
  };
  return (
    <section>
      <h3>
        <Icon name="playlistAdd" size={18} /> {t("addToPlaylist")}
      </h3>
      {lists === null ? (
        <p className="mc-muted">…</p>
      ) : (
        <div className="mc-np-lists">
          {lists.length === 0 && <p className="mc-muted">{t("noPlaylists")}</p>}
          {lists.map((p) => (
            <button key={p.id} className="mc-np-list" onClick={() => addTo(p)}>
              <Icon name="playlist" size={18} />
              <span className="mc-ellipsis">{p.name}</span>
            </button>
          ))}
        </div>
      )}
      <form
        className="mc-np-newlist"
        onSubmit={(e) => {
          e.preventDefault();
          if (!name.trim()) return;
          mc.createPlaylist(name.trim()).then(addTo, (err) =>
            toast(String(err)),
          );
        }}
      >
        <input
          placeholder={t("newPlaylist")}
          aria-label={t("playlistName")}
          value={name}
          onChange={(e) => setName(e.target.value)}
        />
        <button
          type="submit"
          className="mc-btn mc-primary"
          disabled={!name.trim()}
        >
          {t("create")}
        </button>
      </form>
    </section>
  );
}
