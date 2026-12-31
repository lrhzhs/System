import type { ReactNode } from "react";
import type { Track } from "../api/types";
import { Cover } from "./Cover";
import { useMc, useT } from "./context";
import { fmtTime } from "./format";
import { Icon } from "./icons";
import { useMenu } from "./Menu";
import { isPlayable } from "./yt";

/** One song. `track` undefined = still loading (placeholder row). */
const coarsePointer = () => typeof window !== "undefined" && !!window.matchMedia?.("(pointer: coarse)").matches;

export function TrackRow({
  track,
  active,
  onPlay,
  actions,
  onFavorite,
  showCover = true,
  missingLabel,
  missingSub,
}: {
  track: Track | null | undefined;
  active?: boolean;
  onPlay?: () => void;
  actions?: ReactNode;
  onFavorite?: (t: Track) => void;
  showCover?: boolean;
  missingLabel?: string;
  /** Second line of a missing entry (e.g. on which device the song is). */
  missingSub?: string;
}) {
  const t = useT();
  const { mc } = useMc();
  const openMenu = useMenu();
  if (track === undefined) return <div className="mc-row mc-row-loading" />;
  if (track === null)
    return (
      <div className="mc-row mc-row-missing">
        <div className="mc-row-main">
          <div className="mc-row-title">{missingLabel ?? t("missingFile")}</div>
          {missingSub && <div className="mc-row-sub">{missingSub}</div>}
        </div>
        {actions && <div className="mc-row-actions">{actions}</div>}
      </div>
    );
  const yt = track.youtube;
  const sub = yt
    ? [track.artist || yt.channel, track.artist && yt.channel !== track.artist ? yt.channel : ""].filter(Boolean).join(" · ")
    : [track.artist || t("unknownArtist"), track.album].filter(Boolean).join(" · ");
  const dim = !isPlayable(track);
  return (
    <div
      className={"mc-row" + (active ? " mc-active" : "") + (dim ? " mc-row-dim" : "")}
      onDoubleClick={onPlay}
      // Touch: a tap on the row's empty space plays too (a mouse keeps double-click there).
      onClick={(e) => e.target === e.currentTarget && coarsePointer() && onPlay?.()}
    >
      {showCover && (
        <button className="mc-row-cover" onClick={onPlay} aria-label={t("play")} title={t("play")}>
          <Cover track={track} size={36} />
          <span className="mc-row-playover">
            <Icon name="play" size={18} />
          </span>
        </button>
      )}
      <div className="mc-row-main" onClick={onPlay}>
        <div className="mc-row-title">
          <span className="mc-ellipsis">{track.title}</span>
          <SourceChips track={track} />
        </div>
        <div className="mc-row-sub">{sub}</div>
      </div>
      <button
        className={"mc-icon-btn mc-fav" + (track.favorite ? " on" : "")}
        aria-label={t("favorite")}
        title={t("favorite")}
        onClick={() => {
          const next = !track.favorite;
          mc.setFavorite(track.id, next).then(() => onFavorite?.({ ...track, favorite: next }));
        }}
      >
        <Icon name={track.favorite ? "heart" : "heartOutline"} size={16} />
      </button>
      <span className="mc-row-time">{fmtTime(track.durationMs)}</span>
      {actions && <div className="mc-row-actions">{actions}</div>}
      <button className="mc-icon-btn" aria-label={t("more")} title={t("more")} onClick={(e) => openMenu(track, e.currentTarget)}>
        <Icon name="more" size={18} />
      </button>
    </div>
  );
}

/** Where a song comes from: LOCAL, YOUTUBE (red), linked to a local file, or YouTube-only. */
export function SourceChips({ track }: { track: Track }) {
  const t = useT();
  const yt = track.youtube;
  if (!yt)
    return (
      <span className="mc-src mc-src-local" title={t("localHint")}>
        {t("local")}
      </span>
    );
  return (
    <>
      <span className="mc-src mc-src-youtube" title={t("youtubeHint")}>
        {t("youtube")}
      </span>
      {yt.matchedId != null ? (
        <span className="mc-src mc-src-local" title={t("matchedHint")}>
          ⇄ {t("local")}
        </span>
      ) : (
        !yt.embeddable && (
          <span className="mc-src mc-src-off" title={t("notEmbeddableHint")}>
            {t("notEmbeddable")}
          </span>
        )
      )}
    </>
  );
}
