import { useState } from "react";
import { coverUrl } from "../api/client";
import { Icon } from "./icons";

/** Album art thumbnail, loaded only when it scrolls into view. */
export function Cover({ trackId, size = 40, className = "" }: { trackId: number | null | undefined; size?: number; className?: string }) {
  const [failed, setFailed] = useState<number | null>(null);
  const show = trackId != null && failed !== trackId;
  return (
    <div className={"mc-cover " + className} style={{ width: size, height: size }}>
      {show ? (
        <img src={coverUrl(trackId)} alt="" loading="lazy" decoding="async" draggable={false} onError={() => setFailed(trackId)} />
      ) : (
        <Icon name="note" size={Math.round(size * 0.45)} />
      )}
    </div>
  );
}
