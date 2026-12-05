import { useEffect, useState } from "react";
import type { MatchCandidate, Track } from "../api/types";
import { Cover } from "./Cover";
import { useMc, useT } from "./context";
import { fmtTime } from "./format";
import { useDebounced } from "./hooks";
import { Icon } from "./icons";

/**
 * Link a YouTube video to a local file the user has (legally), so playlists play the file.
 * Shows the likeliest local songs first; a search finds any other.
 */
export function MatchDialog({ track, onClose, onChanged }: { track: Track; onClose: () => void; onChanged?: (t: Track) => void }) {
  const t = useT();
  const { mc, toast, bumpLibrary } = useMc();
  const [candidates, setCandidates] = useState<MatchCandidate[] | null>(null);
  const [search, setSearch] = useState("");
  const [found, setFound] = useState<Track[] | null>(null);
  const [current, setCurrent] = useState<Track | null>(null);
  const matchedId = track.youtube?.matchedId ?? null;

  useEffect(() => {
    let alive = true;
    mc.youtubeMatchCandidates(track.id).then(
      (c) => alive && setCandidates(c),
      (e) => alive && (toast(String(e)), setCandidates([])),
    );
    if (matchedId != null) mc.getTracks([matchedId]).then((r) => alive && setCurrent(r[0] ?? null), () => {});
    return () => {
      alive = false;
    };
  }, [mc, track.id, matchedId, toast]);

  const find = useDebounced((q: string) => {
    if (!q.trim()) return setFound(null);
    mc.queryTracks({ search: q.trim(), limit: 20 }).then((p) => setFound(p.items.filter((x) => !x.youtube)), () => setFound([]));
  }, 200);

  useEffect(() => {
    const k = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", k);
    return () => window.removeEventListener("keydown", k);
  }, [onClose]);

  const choose = async (local: Track | null) => {
    try {
      const updated = await mc.youtubeSetMatch(track.id, local?.id ?? null);
      bumpLibrary();
      toast(local ? t("ytMatched", { title: local.title }) : t("ytUnmatch"));
      if (updated) onChanged?.(updated);
      onClose();
    } catch (e) {
      toast(String(e));
    }
  };

  const row = (x: Track, score?: number) => (
    <div key={x.id} className="mc-candidate">
      <Cover track={x} size={36} />
      <div className="mc-row-main">
        <div className="mc-row-title">
          <span className="mc-ellipsis">{x.title}</span>
        </div>
        <div className="mc-row-sub">{[x.artist || t("unknownArtist"), x.album, fmtTime(x.durationMs)].filter(Boolean).join(" · ")}</div>
      </div>
      {score != null && <span className="mc-muted">{t("matchScore", { n: Math.round(score * 100) })}</span>}
      {x.id === matchedId ? (
        <button className="mc-btn" onClick={() => choose(null)}>
          {t("ytUnmatch")}
        </button>
      ) : (
        <button className="mc-btn mc-primary" onClick={() => choose(x)}>
          {t("ytMatchUse")}
        </button>
      )}
    </div>
  );

  const list = found ?? candidates?.map((c) => c.track) ?? [];
  const scores = new Map(candidates?.map((c) => [c.track.id, c.score]));

  return (
    <div className="mc-modal-backdrop" onMouseDown={onClose}>
      <div className="mc-modal" role="dialog" aria-modal="true" aria-label={t("ytMatchTitle")} onMouseDown={(e) => e.stopPropagation()}>
        <div className="mc-modal-head">
          <span className="mc-src mc-src-youtube">{t("youtube")}</span>
          <span className="mc-ellipsis">{track.title}</span>
          <span className="mc-spacer" />
          <button className="mc-icon-btn" aria-label={t("close")} title={t("close")} onClick={onClose}>
            <Icon name="close" size={16} />
          </button>
        </div>
        <p className="mc-muted">
          {t("ytMatchTitle")} ({fmtTime(track.durationMs)}). {t("ytMatchHint")}
        </p>
        {current && (
          <>
            <div className="mc-menu-sep">{t("matchedHint")}</div>
            {row(current)}
          </>
        )}
        <input
          className="mc-search mc-wide"
          placeholder={t("search")}
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            find(e.target.value);
          }}
        />
        {candidates === null && !found && <p className="mc-busy">…</p>}
        {candidates?.length === 0 && !found && <p className="mc-muted">{t("ytMatchNone")}</p>}
        {found?.length === 0 && <p className="mc-muted">{t("noResults")}</p>}
        {list.filter((x) => x.id !== current?.id).map((x) => row(x, found ? undefined : scores.get(x.id)))}
      </div>
    </div>
  );
}
