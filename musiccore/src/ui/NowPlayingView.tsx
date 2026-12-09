import { useEffect, useState } from "react";
import { coverUrl } from "../api/client";
import type { PlayerSnapshot, Repeat, Track } from "../api/types";
import { useAction, useMc, useT } from "./context";
import { useDebounced } from "./hooks";
import { Icon } from "./icons";
import { SeekBar } from "./NowPlayingBar";
import { SourceChips } from "./TrackRow";
import { safeThumb } from "./yt";

/** Big cover: the large version, else the thumbnail, else a note. YouTube shows its thumbnail. */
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
  return (
    <div className={"mc-np-cover" + (src ? "" : " empty")}>
      {src ? (
        <img
          key={src}
          src={src}
          alt=""
          draggable={false}
          referrerPolicy="no-referrer"
          onError={() => setFailed((n) => n + 1)}
        />
      ) : (
        <Icon name="note" size={96} />
      )}
    </div>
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

/**
 * Full "now playing" screen: big cover, title, seek bar, controls, and plain-word switches
 * for shuffle and repeat (off / all songs / this song).
 */
export function NowPlayingView({
  snap,
  onClose,
  onOpenQueue,
  onOpenLyrics,
}: {
  snap: PlayerSnapshot | null;
  onClose: () => void;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
}) {
  const t = useT();
  const { mc, bumpLibrary } = useMc();
  const run = useAction();
  const track = snap?.track ?? null;
  const playing = snap?.status === "playing";
  const repeat = snap?.repeat ?? "off";
  const shuffle = !!snap?.shuffle;
  const can = !!snap?.queueLength;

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

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const bg =
    track && !track.youtube && track.id >= 0
      ? coverUrl(track.id)
      : track?.youtube
        ? safeThumb(track.youtube.thumb)
        : "";

  return (
    <section className="mc-np" aria-label={t("nowPlaying")}>
      {bg && (
        <div
          className="mc-np-bg"
          style={{ backgroundImage: `url("${bg}")` }}
          aria-hidden="true"
        />
      )}
      <header className="mc-np-head">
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
          className="mc-icon-btn"
          aria-label={t("lyrics")}
          title={t("lyrics")}
          disabled={!track}
          onClick={onOpenLyrics}
        >
          <Icon name="lyrics" size={22} />
        </button>
        <button
          className="mc-icon-btn"
          aria-label={t("queue")}
          title={t("queue")}
          onClick={onOpenQueue}
        >
          <Icon name="queue" size={22} />
        </button>
      </header>

      <div className="mc-np-body">
        {/* YouTube videos show in the official player below instead. */}
        {!track?.youtube && <BigCover track={track} />}

        <div className="mc-np-side">
          <div className="mc-np-info">
            <div className="mc-np-text">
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
            {track && !track.youtube && track.id >= 0 && (
              <button
                className={"mc-icon-btn mc-np-fav" + (favorite ? " on" : "")}
                aria-label={t(favorite ? "unfavorite" : "favorite")}
                aria-pressed={favorite}
                title={t(favorite ? "unfavorite" : "favorite")}
                onClick={() => {
                  const on = !favorite;
                  setFav({ id: track.id, on });
                  run(mc.setFavorite(track.id, on).then(bumpLibrary));
                }}
              >
                <Icon name={favorite ? "heart" : "heartOutline"} size={24} />
              </button>
            )}
          </div>

          <SeekBar snap={snap} className="mc-np-seek" />

          <div className="mc-np-controls">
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
          </div>

          <div className="mc-np-modes">
            <button
              className={"mc-np-mode" + (shuffle ? " on" : "")}
              aria-pressed={shuffle}
              onClick={() => run(mc.setShuffle(!shuffle))}
            >
              <Icon name="shuffle" size={18} />
              <span>
                {t("shuffle")}: <b>{t(shuffle ? "on" : "off")}</b>
              </span>
            </button>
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
    </section>
  );
}
