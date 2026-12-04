import type { ReactNode } from "react";
import type { Track } from "../api/types";
import { Cover } from "./Cover";
import { useMc, useT } from "./context";
import { fmtTime } from "./format";
import { Icon } from "./icons";
import { useMenu } from "./Menu";

/** One song. `track` undefined = still loading (placeholder row). */
export function TrackRow({
  track,
  active,
  onPlay,
  actions,
  onFavorite,
  showCover = true,
  missingLabel,
}: {
  track: Track | null | undefined;
  active?: boolean;
  onPlay?: () => void;
  actions?: ReactNode;
  onFavorite?: (t: Track) => void;
  showCover?: boolean;
  missingLabel?: string;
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
        </div>
        {actions && <div className="mc-row-actions">{actions}</div>}
      </div>
    );
  const sub = [track.artist || t("unknownArtist"), track.album].filter(Boolean).join(" · ");
  return (
    <div className={"mc-row" + (active ? " mc-active" : "")} onDoubleClick={onPlay}>
      {showCover && (
        <button className="mc-row-cover" onClick={onPlay} aria-label={t("play")} title={t("play")}>
          <Cover trackId={track.id} size={36} />
          <span className="mc-row-playover">
            <Icon name="play" size={18} />
          </span>
        </button>
      )}
      <div className="mc-row-main" onClick={onPlay}>
        <div className="mc-row-title">
          <span className="mc-ellipsis">{track.title}</span>
          <span className="mc-src mc-src-local" title={t("localHint")}>
            {t("local")}
          </span>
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
