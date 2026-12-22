import { useCallback, useEffect, useState } from "react";
import type { MissingSong, Playlist, PlaylistItem, SyncTransfer } from "../api/types";
import { useAction, useMc, useT } from "./context";
import { fmtTime, fmtTotal } from "./format";
import { Icon } from "./icons";
import { TrackRow } from "./TrackRow";
import { isPlayable } from "./yt";

export function PlaylistsView({ currentTrackId }: { currentTrackId: number | null }) {
  const t = useT();
  const { mc, libraryVersion, toast } = useMc();
  const run = useAction();
  const [lists, setLists] = useState<Playlist[] | null>(null);
  const [open, setOpen] = useState<Playlist | null>(null);
  const [name, setName] = useState("");

  const reload = useCallback(() => mc.listPlaylists().then(setLists, (e) => toast(String(e))), [mc, toast]);
  useEffect(() => {
    reload();
  }, [reload, libraryVersion]);

  if (open) return <PlaylistDetail playlist={open} onBack={() => (setOpen(null), reload())} currentTrackId={currentTrackId} />;

  return (
    <div className="mc-view">
      <form
        className="mc-toolbar"
        onSubmit={(e) => {
          e.preventDefault();
          if (!name.trim()) return;
          run(mc.createPlaylist(name.trim()).then(() => (setName(""), reload())));
        }}
      >
        <input className="mc-search" placeholder={t("playlistName")} value={name} onChange={(e) => setName(e.target.value)} />
        <button className="mc-btn mc-primary" type="submit" disabled={!name.trim()}>
          <Icon name="plus" size={16} /> {t("newPlaylist")}
        </button>
      </form>
      {lists?.length === 0 && <p className="mc-empty">{t("noPlaylists")}</p>}
      <div className="mc-scroll">
        {lists?.map((p) => (
          <div key={p.id} className="mc-row mc-row-btn" onClick={() => setOpen(p)}>
            <div className="mc-avatar">
              <Icon name="note" size={18} />
            </div>
            <div className="mc-row-main">
              <div className="mc-row-title">{p.name}</div>
              <div className="mc-row-sub">
                {t("tracksCount", { n: p.items })} · {fmtTotal(p.durationMs)}
              </div>
            </div>
            <button
              className="mc-icon-btn"
              aria-label={t("play")}
              title={t("play")}
              onClick={(e) => {
                e.stopPropagation();
                run(mc.playPlaylist(p.id, { startIndex: 0 }));
              }}
            >
              <Icon name="play" />
            </button>
          </div>
        ))}
      </div>
    </div>
  );
}

function PlaylistDetail({ playlist, onBack, currentTrackId }: { playlist: Playlist; onBack: () => void; currentTrackId: number | null }) {
  const t = useT();
  const { mc, toast, libraryVersion } = useMc();
  const run = useAction();
  const [items, setItems] = useState<PlaylistItem[] | null>(null);
  const [title, setTitle] = useState(playlist.name);
  const [renaming, setRenaming] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);

  const [missing, setMissing] = useState<Map<string, MissingSong>>(new Map());
  const [transfer, setTransfer] = useState<SyncTransfer | null>(null);

  const reload = useCallback(
    () =>
      mc.playlistItems(playlist.id).then((its) => {
        setItems(its);
        // Where the songs that are not on this device are (needs sync; quietly nothing without it).
        if (its.some((i) => i.kind === "local" && !i.track))
          mc.syncMissing(playlist.id).then((m) => setMissing(new Map(m.map((x) => [x.uid, x]))), () => setMissing(new Map()));
        else setMissing(new Map());
      }, (e) => toast(String(e))),
    [mc, playlist.id, toast],
  );
  useEffect(() => {
    reload();
  }, [reload, libraryVersion]);
  useEffect(() => mc.on("syncTransfer", (tr) => setTransfer(tr.kind === "download" ? tr : null)), [mc]);
  useEffect(() => mc.on("sync", (s) => !s.transfer && setTransfer(null)), [mc]);
  const downloadable = [...missing.values()].filter((m) => m.available).length;
  const missingSub = (it: PlaylistItem) => {
    const m = missing.get(it.ref);
    if (!m?.device && !it.hint) return undefined; // the title already says the file is missing
    const len = it.hint?.d ? " · " + fmtTime(it.hint.d) : "";
    return (m?.device ? t("missingOn", { device: m.device }) : t("missingHere")) + len;
  };
  const missingLabel = (it: PlaylistItem) =>
    it.kind === "local" && it.hint ? [it.hint.t, it.hint.a].filter(Boolean).join(" – ") : undefined;

  // Index among playable items (missing files and YouTube-only videos are skipped when playing).
  const playableIndex = (pos: number) => (items ?? []).filter((x) => isPlayable(x.track) && x.pos < pos).length;
  const anyPlayable = items?.some((i) => isPlayable(i.track)) ?? false;

  return (
    <div className="mc-view">
      <div className="mc-toolbar">
        <button className="mc-icon-btn" onClick={onBack} aria-label={t("back")} title={t("back")}>
          <Icon name="back" />
        </button>
        {renaming ? (
          <form
            className="mc-inline-form"
            onSubmit={(e) => {
              e.preventDefault();
              run(mc.renamePlaylist(playlist.id, title).then(() => setRenaming(false)));
            }}
          >
            <input autoFocus value={title} onChange={(e) => setTitle(e.target.value)} />
            <button className="mc-btn mc-primary" type="submit">
              {t("rename")}
            </button>
          </form>
        ) : (
          <div className="mc-toolbar-title" onDoubleClick={() => setRenaming(true)}>
            {title}
          </div>
        )}
        <span className="mc-muted">{items ? t("tracksCount", { n: items.length }) : ""}</span>
        <div className="mc-spacer" />
        <button className="mc-btn mc-primary" disabled={!anyPlayable} onClick={() => run(mc.playPlaylist(playlist.id, { startIndex: 0, shuffle: false }))}>
          <Icon name="play" size={16} /> {t("playAll")}
        </button>
        <button className="mc-btn" disabled={!anyPlayable} onClick={() => run(mc.playPlaylist(playlist.id, { startIndex: 0, shuffle: true }))}>
          <Icon name="shuffle" size={16} /> {t("shuffleAll")}
        </button>
        {!renaming && (
          <button className="mc-btn" onClick={() => setRenaming(true)}>
            {t("rename")}
          </button>
        )}
        {downloadable > 0 && !transfer && (
          <button
            className="mc-btn"
            onClick={() => run(mc.syncDownloadMissing(playlist.id).then((n) => toast(t("downloadStarted", { n }))))}
          >
            <Icon name="download" size={16} /> {t("downloadMissing", { n: downloadable })}
          </button>
        )}
        {transfer && (
          <span className="mc-muted mc-ellipsis">
            {t("syncDownloading", { done: transfer.done, total: transfer.total, title: transfer.title })}
          </span>
        )}
        <button
          className={"mc-btn" + (confirmDelete ? " mc-danger" : "")}
          onClick={() => (confirmDelete ? run(mc.deletePlaylist(playlist.id).then(onBack)) : setConfirmDelete(true))}
          onBlur={() => setConfirmDelete(false)}
        >
          <Icon name="trash" size={16} /> {confirmDelete ? t("delete") + "?" : t("delete")}
        </button>
      </div>
      {items?.length === 0 && <p className="mc-empty">{t("emptyPlaylist")}</p>}
      <div className="mc-scroll">
        {items?.map((it, i) => (
          <TrackRow
            key={it.pos}
            track={it.track}
            missingLabel={missingLabel(it)}
            missingSub={it.kind === "local" && !it.track ? missingSub(it) : undefined}
            active={it.track?.id === currentTrackId}
            onPlay={isPlayable(it.track) ? () => run(mc.playPlaylist(playlist.id, { startIndex: playableIndex(it.pos) })) : undefined}
            onFavorite={reload}
            actions={
              <>
                <button className="mc-icon-btn" disabled={i === 0} aria-label={t("moveUp")} title={t("moveUp")} onClick={() => run(mc.moveInPlaylist(playlist.id, i, i - 1).then(reload))}>
                  <Icon name="up" size={16} />
                </button>
                <button
                  className="mc-icon-btn"
                  disabled={i === items.length - 1}
                  aria-label={t("moveDown")}
                  title={t("moveDown")}
                  onClick={() => run(mc.moveInPlaylist(playlist.id, i, i + 1).then(reload))}
                >
                  <Icon name="down" size={16} />
                </button>
                <button className="mc-icon-btn" aria-label={t("remove")} title={t("remove")} onClick={() => run(mc.removeFromPlaylist(playlist.id, [i]).then(reload))}>
                  <Icon name="close" size={16} />
                </button>
              </>
            }
          />
        ))}
      </div>
    </div>
  );
}
