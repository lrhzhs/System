import { useEffect, useState } from "react";
import type { IdentifyCandidate, Track } from "../api/types";
import { useMc, useT } from "./context";
import { Icon } from "./icons";

/** "Identify song": Chromaprint fingerprint → AcoustID → pick a match → use its details. */
export function IdentifyDialog({
  track,
  onClose,
  onApplied,
}: {
  track: Track;
  onClose: () => void;
  onApplied?: (t: Track) => void;
}) {
  const t = useT();
  const { mc, toast, bumpLibrary } = useMc();
  const [list, setList] = useState<IdentifyCandidate[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    setList(null);
    setError(null);
    mc.identifyTrack(track.id).then(
      (c) => alive && setList(c),
      (e) => {
        if (!alive) return;
        const m = String(e);
        setError(
          m === "acoustidKeyMissing"
            ? t("acoustidKeyMissing")
            : /invalid API key/i.test(m)
              ? t("acoustidKeyInvalid")
              : m,
        );
      },
    );
    return () => {
      alive = false;
    };
  }, [mc, track.id, t]);

  useEffect(() => {
    const k = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", k);
    return () => window.removeEventListener("keydown", k);
  }, [onClose]);

  const apply = async (c: IdentifyCandidate) => {
    try {
      const updated = await mc.applyIdentity(track.id, c);
      bumpLibrary();
      toast(t("applied"));
      if (updated) onApplied?.(updated);
      onClose();
    } catch (e) {
      toast(String(e));
    }
  };

  return (
    <div className="mc-modal-backdrop" onMouseDown={onClose}>
      <div
        className="mc-modal"
        role="dialog"
        aria-modal="true"
        aria-label={t("identify")}
        onMouseDown={(e) => e.stopPropagation()}
      >
        <div className="mc-modal-head">
          <Icon name="fingerprint" size={18} />
          <span className="mc-ellipsis">
            {t("identify")}: {track.title}
          </span>
          <span className="mc-spacer" />
          <button
            className="mc-icon-btn"
            aria-label={t("close")}
            title={t("close")}
            onClick={onClose}
          >
            <Icon name="close" size={16} />
          </button>
        </div>
        <p className="mc-muted">{t("identifyHint")}</p>
        {!list && !error && <p className="mc-busy">{t("identifying")}</p>}
        {error && <p className="mc-error">{error}</p>}
        {list?.length === 0 && <p className="mc-muted">{t("noMatch")}</p>}
        {list?.map((c) => (
          <div key={c.recordingId} className="mc-candidate">
            <div className="mc-row-main">
              <div className="mc-row-title">
                <span className="mc-ellipsis">{c.title}</span>
              </div>
              <div className="mc-row-sub">
                {[c.artist, c.album].filter(Boolean).join(" · ")}
              </div>
            </div>
            <span className="mc-muted">
              {t("matchScore", { n: Math.round(c.score * 100) })}
            </span>
            <button className="mc-btn mc-primary" onClick={() => apply(c)}>
              {t("apply")}
            </button>
          </div>
        ))}
      </div>
    </div>
  );
}
