import { useEffect, useRef, useState } from "react";
import type { PlayerSnapshot, Repeat } from "../api/types";
import { Cover } from "./Cover";
import { useAction, useMc, useT } from "./context";
import { fmtTime } from "./format";
import { useDebounced, usePosition } from "./hooks";
import { Icon } from "./icons";
import { swipeStyle, useSwipe, useSwipeEnabled } from "./swipe";
import { seekBy, SKIP_MS } from "./seek";
import { SourceChips } from "./TrackRow";

const NEXT_REPEAT: Record<Repeat, Repeat> = { off: "all", all: "one", one: "off" };

/** Position slider with elapsed and total time; seeks when the user lets go. */
export function SeekBar({ snap, className = "mc-bar-seek" }: { snap: PlayerSnapshot | null; className?: string }) {
  const t = useT();
  const { mc } = useMc();
  const run = useAction();
  const pos = usePosition(snap);
  const track = snap?.track ?? null;
  const dur = track?.durationMs ?? 0;
  const [dragging, setDragging] = useState<number | null>(null);
  const shown = dragging ?? pos;
  const commit = () => {
    if (dragging != null) run(mc.seek(dragging));
    setDragging(null);
  };
  return (
    <div className={className}>
      <span>{fmtTime(shown)}</span>
      <input
        type="range"
        min={0}
        max={Math.max(1, dur)}
        step={1000}
        value={Math.min(shown, dur)}
        disabled={!track}
        aria-label={t("seek")}
        onChange={(e) => setDragging(Number(e.target.value))}
        onPointerUp={commit}
        onKeyUp={commit}
      />
      <span>{fmtTime(dur)}</span>
    </div>
  );
}

export function NowPlayingBar({
  snap,
  onOpenNowPlaying,
  onOpenLyrics,
}: {
  snap: PlayerSnapshot | null;
  onOpenNowPlaying: () => void;
  onOpenLyrics: () => void;
}) {
  const t = useT();
  const { mc } = useMc();
  const run = useAction();
  const track = snap?.track ?? null;
  const [vol, setVol] = useState(snap?.volume ?? 0.8);
  const pushVol = useDebounced((v: number) => run(mc.setVolume(v)), 80);
  useEffect(() => {
    if (snap) setVol(snap.volume);
  }, [snap?.volume]); // eslint-disable-line react-hooks/exhaustive-deps

  const playing = snap?.status === "playing";
  const repeat = snap?.repeat ?? "off";
  const can = !!snap?.queueLength;

  // Swipe the song: left = next, right = previous, up = open the now-playing screen.
  const trackRef = useRef<HTMLButtonElement>(null);
  const swipe = useSwipe(
    trackRef,
    {
      left: can ? () => run(mc.next()) : undefined,
      right: can ? () => run(mc.previous()) : undefined,
      up: onOpenNowPlaying,
    },
    useSwipeEnabled(),
  );

  return (
    <div className="mc-bar">
      <button ref={trackRef} className="mc-bar-track" onClick={onOpenNowPlaying} title={t("openNowPlaying")}>
        <span className="mc-bar-slide" style={swipeStyle({ ...swipe, x: swipe.x / 2, y: Math.min(0, swipe.y) / 2 }, true)}>
          <Cover track={track} size={44} />
          <div className="mc-bar-text">
          <div className="mc-bar-title">{track ? track.title : t("nothingPlaying")}</div>
          <div className="mc-bar-sub">
            {track && <SourceChips track={track} />}
            <span className="mc-ellipsis">{track ? track.artist || t("unknownArtist") : ""}</span>
          </div>
          </div>
        </span>
      </button>
      <div className="mc-bar-center">
        <div className="mc-bar-controls">
          <button className={"mc-icon-btn" + (snap?.shuffle ? " on" : "")} aria-label={t("shuffle")} title={t("shuffle")} onClick={() => run(mc.setShuffle(!snap?.shuffle))}>
            <Icon name="shuffle" size={18} />
          </button>
          <button className="mc-icon-btn mc-bar-skip5" aria-label={t("back5")} title={t("back5")} disabled={!track} onClick={() => run(seekBy(mc, snap, -SKIP_MS))}>
            <Icon name="back5" size={20} />
          </button>
          <button className="mc-icon-btn" aria-label={t("previous")} title={t("previous")} disabled={!snap?.queueLength} onClick={() => run(mc.previous())}>
            <Icon name="prev" />
          </button>
          <button className="mc-play" aria-label={playing ? t("pause") : t("play")} title={playing ? t("pause") : t("play")} disabled={!snap?.queueLength} onClick={() => run(mc.toggle())}>
            <Icon name={playing ? "pause" : "play"} size={22} />
          </button>
          <button className="mc-icon-btn" aria-label={t("next")} title={t("next")} disabled={!snap?.queueLength} onClick={() => run(mc.next())}>
            <Icon name="next" />
          </button>
          <button className="mc-icon-btn mc-bar-skip5" aria-label={t("fwd5")} title={t("fwd5")} disabled={!track} onClick={() => run(seekBy(mc, snap, SKIP_MS))}>
            <Icon name="fwd5" size={20} />
          </button>
          <button
            className={"mc-icon-btn" + (repeat !== "off" ? " on" : "")}
            aria-label={t(repeat === "one" ? "repeatOne" : repeat === "all" ? "repeatAll" : "repeatOff")}
            title={t(repeat === "one" ? "repeatOne" : repeat === "all" ? "repeatAll" : "repeatOff")}
            onClick={() => run(mc.setRepeat(NEXT_REPEAT[repeat]))}
          >
            <Icon name={repeat === "one" ? "repeatOne" : "repeat"} size={18} />
          </button>
        </div>
        <SeekBar snap={snap} />
      </div>
      <div className="mc-bar-right">
        <button className="mc-icon-btn mc-lyrics-btn" aria-label={t("lyrics")} title={t("lyrics")} disabled={!track} onClick={onOpenLyrics}>
          <Icon name="lyrics" size={18} />
        </button>
        {snap?.sleep && (
          <span className="mc-sleep-badge" title={t("sleepTimer")}>
            <Icon name="moon" size={14} />
          </span>
        )}
        <Icon name="volume" size={18} />
        <input
          className="mc-volume"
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
  );
}
