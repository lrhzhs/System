import { useState } from "react";
import { coverUrl } from "../api/client";
import type { Track } from "../api/types";
import { Icon } from "./icons";
import { safeThumb } from "./yt";

/**
 * Album art thumbnail, loaded only when it scrolls into view. YouTube videos show their
 * thumbnail (from i.ytimg.com, so only while online).
 */
export function Cover({
  trackId,
  track,
  size = 40,
  className = "",
}: {
  trackId?: number | null;
  track?: Track | null;
  size?: number;
  className?: string;
}) {
  const id = track ? track.id : trackId;
  const src = track?.youtube ? safeThumb(track.youtube.thumb) || null : id != null && id >= 0 ? coverUrl(id) : null;
  const [failed, setFailed] = useState<string | null>(null);
  const show = src != null && failed !== src;
  return (
    <div className={"mc-cover " + (track?.youtube ? "mc-cover-yt " : "") + className} style={{ width: size, height: size }}>
      {show ? (
        <img
          src={src}
          alt=""
          loading="lazy"
          decoding="async"
          draggable={false}
          referrerPolicy="no-referrer"
          onError={() => setFailed(src)}
        />
      ) : (
        <Icon name="note" size={Math.round(size * 0.45)} />
      )}
    </div>
  );
}
