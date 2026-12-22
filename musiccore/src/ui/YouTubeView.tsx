import { useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import type { Track, YtPlaylistRow, YtStatus, YtVideo } from "../api/types";
import { locale } from "../i18n";
import { useAction, useMc, useT } from "./context";
import { Icon } from "./icons";
import { TrackRow } from "./TrackRow";
import { VirtualList } from "./VirtualList";
import { YouTubeLinkPlayer } from "./YouTubeLink";
import { YtClientForm, YtGuide, YtSearch, YtSetup } from "./YouTubeSetup";
import { errorText, GOOGLE_PERMISSIONS, GOOGLE_PRIVACY, isPlayable, safeThumb, YT_TERMS } from "./yt";

const ROW = 52;

/** YouTube tab: connect (with the terms), the user's playlists, and their videos. */
export function YouTubeView({ currentTrackId }: { currentTrackId: number | null }) {
  const t = useT();
  const { mc, toast } = useMc();
  const [status, setStatus] = useState<YtStatus | null>(null);
  const [open, setOpen] = useState<YtPlaylistRow | null>(null);
  // A search result to play in the link player.
  const [request, setRequest] = useState<{ video: string; nonce: number } | null>(null);
  const playVideo = useCallback((v: YtVideo) => setRequest({ video: v.videoId, nonce: Date.now() }), []);

  const reload = useCallback(() => mc.youtubeStatus().then(setStatus, (e) => toast(String(e))), [mc, toast]);
  useEffect(() => {
    reload();
    return mc.on("youtubeSync", () => reload());
  }, [mc, reload]);

  if (status?.signedIn && open) return <YtPlaylistDetail playlist={open} onBack={() => setOpen(null)} currentTrackId={currentTrackId} />;
  // Playing a pasted link needs no sign-in; the account part (own playlists) comes below it.
  return (
    <div className="mc-view">
      <YouTubeLinkPlayer request={request} />
      {!status ? null : !status.configured ? (
        status.canSetClient ? (
          <div className="mc-scroll">
            <YtSetup status={status} onStatus={setStatus} />
          </div>
        ) : (
          <div className="mc-pad">
            <p className="mc-note">{t("ytNotConfigured")}</p>
          </div>
        )
      ) : !status.signedIn ? (
        <Connect status={status} onStatus={setStatus} />
      ) : (
        <Account status={status} onStatus={setStatus} onOpen={setOpen} onPlayVideo={playVideo} />
      )}
    </div>
  );
}

/** Opens a link in the system browser (Tauri does not open new windows). */
export function ExtLink({ href, children }: { href: string; children: ReactNode }) {
  const { mc, toast } = useMc();
  return (
    <a
      href={href}
      target="_blank"
      rel="noreferrer noopener"
      onClick={(e) => {
        e.preventDefault();
        mc.openExternal(href).catch((err) => toast(String(err)));
      }}
    >
      {children}
    </a>
  );
}

function Connect({ status, onStatus }: { status: YtStatus; onStatus: (s: YtStatus) => void }) {
  const t = useT();
  const { mc, toast } = useMc();
  const [agreed, setAgreed] = useState(false);
  const [busy, setBusy] = useState(status.signingIn);

  const connect = async () => {
    setBusy(true);
    try {
      const s = await mc.youtubeSignIn();
      onStatus(s);
      if (s.signedIn) {
        const r = await mc.youtubeSync(true);
        toast(t("ytSynced", { playlists: r.playlists, videos: r.videos }));
      }
    } catch (e) {
      const m = String(e);
      if (m !== "cancelled") toast(m === "signInTimeout" ? t("ytSigningIn") : errorText(t, m));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="mc-view mc-scroll mc-pad">
      <div className="mc-yt-connect">
        <h2>
          <span className="mc-src mc-src-youtube">{t("youtube")}</span>
        </h2>
        {status.expired && <p className="mc-error">{t("ytExpired")}</p>}
        <p>{t("ytIntro")}</p>
        <ul className="mc-yt-points">
          <li>{t("ytWhat1")}</li>
          <li>{t("ytWhat2")}</li>
          <li>{t("ytWhat3")}</li>
          <li>{t("ytWhat4")}</li>
        </ul>
        <p className="mc-muted">
          {t("ytApiNote")} <ExtLink href={YT_TERMS}>{t("ytTerms")}</ExtLink> · <ExtLink href={GOOGLE_PRIVACY}>{t("ytPrivacy")}</ExtLink> ·{" "}
          <ExtLink href={GOOGLE_PERMISSIONS}>{t("ytRevoke")}</ExtLink>
        </p>
        <label className="mc-check">
          <input type="checkbox" checked={agreed} disabled={busy} onChange={(e) => setAgreed(e.target.checked)} />
          <span>{t("ytAgree")}</span>
        </label>
        {busy ? (
          <div className="mc-row-inline">
            <span className="mc-busy">{t("ytSigningIn")}</span>
            <button className="mc-btn" onClick={() => mc.youtubeCancelSignIn().catch(() => {})}>
              {t("cancel")}
            </button>
          </div>
        ) : (
          <button className="mc-btn mc-primary" disabled={!agreed} onClick={connect}>
            {t("ytConnect")}
          </button>
        )}
        <p className="mc-muted">{t(status.secureStorage ? "ytSecure" : "ytNotSecure")}</p>
        <details className="mc-yt-help">
          <summary>{t(status.canSetClient ? "ytSetupChange" : "ytSetupHelp")}</summary>
          <p className="mc-muted">{t(status.canSetClient ? "ytSetupIntro" : "ytSetupIntroAndroid")}</p>
          <YtGuide android={!status.canSetClient} />
          {status.canSetClient && <YtClientForm status={status} onStatus={onStatus} />}
        </details>
      </div>
    </div>
  );
}

function Account({
  status,
  onStatus,
  onOpen,
  onPlayVideo,
}: {
  status: YtStatus;
  onStatus: (s: YtStatus) => void;
  onOpen: (p: YtPlaylistRow) => void;
  onPlayVideo: (v: YtVideo) => void;
}) {
  const t = useT();
  const { mc, lang, toast } = useMc();
  const [lists, setLists] = useState<YtPlaylistRow[] | null>(null);
  const [syncing, setSyncing] = useState(false);
  const [confirm, setConfirm] = useState(false);

  const load = useCallback(() => mc.youtubePlaylists().then(setLists, (e) => toast(String(e))), [mc, toast]);
  useEffect(() => {
    load();
    return mc.on("youtubeSync", () => load());
  }, [mc, load]);

  const sync = async () => {
    setSyncing(true);
    try {
      const r = await mc.youtubeSync(true);
      toast(t("ytSynced", { playlists: r.playlists, videos: r.videos }) + (r.removed ? " · " + t("ytRemoved", { n: r.removed }) : ""));
    } catch (e) {
      toast(errorText(t, String(e)));
    } finally {
      setSyncing(false);
      mc.youtubeStatus().then(onStatus, () => {});
    }
  };

  const disconnect = async () => {
    try {
      await mc.youtubeSignOut();
      toast(t("ytDisconnected"));
      onStatus(await mc.youtubeStatus());
    } catch (e) {
      toast(String(e));
    }
  };

  const when = status.lastSync
    ? t("ytLastSync", { when: new Date(status.lastSync).toLocaleString(locale(lang), { dateStyle: "medium", timeStyle: "short" }) })
    : t("ytNeverSynced");

  return (
    <div className="mc-view">
      <div className="mc-toolbar">
        <span className="mc-src mc-src-youtube">{t("youtube")}</span>
        <div className="mc-yt-account">
          <div className="mc-ellipsis">{t("ytSignedInAs", { name: status.channel || "—" })}</div>
          <div className="mc-muted">{when}</div>
        </div>
        <div className="mc-spacer" />
        <button className="mc-btn" disabled={syncing} onClick={sync}>
          {syncing ? "…" : t("ytRefresh")}
        </button>
        <button className={"mc-btn" + (confirm ? " mc-danger" : "")} onClick={() => (confirm ? disconnect() : setConfirm(true))} onBlur={() => setConfirm(false)}>
          {confirm ? t("ytDisconnectConfirm") : t("ytDisconnect")}
        </button>
      </div>
      {status.expired && <p className="mc-error mc-pad">{t("ytExpired")}</p>}
      <div className="mc-scroll">
        <YtSearch onPlay={onPlayVideo} />
        {lists?.length === 0 && <p className="mc-empty">{syncing ? "…" : t("ytNoPlaylists")}</p>}
        {lists?.map((p) => (
          <div key={p.id} className="mc-row mc-row-btn" onClick={() => onOpen(p)}>
            <YtThumb url={safeThumb(p.thumb)} />
            <div className="mc-row-main">
              <div className="mc-row-title">
                <span className="mc-ellipsis">{p.special === "likes" ? t("ytLikes") : p.title}</span>
              </div>
              <div className="mc-row-sub">
                {t("tracksCount", { n: p.itemCount })}
                {p.hidden ? " · " + t("ytHidden", { n: p.hidden }) : ""}
              </div>
            </div>
            <button
              className="mc-icon-btn"
              aria-label={t("play")}
              title={t("play")}
              onClick={(e) => {
                e.stopPropagation();
                mc.youtubePlaylistTracks(p.id)
                  .then(() => mc.playYoutubePlaylist(p.id, null, false))
                  .catch((err) => toast(errorText(t, String(err))));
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

function YtThumb({ url }: { url: string }) {
  const [failed, setFailed] = useState(false);
  return (
    <div className="mc-avatar mc-yt-thumb">
      {url && !failed ? <img src={url} alt="" loading="lazy" referrerPolicy="no-referrer" onError={() => setFailed(true)} /> : <Icon name="note" size={18} />}
    </div>
  );
}

function YtPlaylistDetail({ playlist, onBack, currentTrackId }: { playlist: YtPlaylistRow; onBack: () => void; currentTrackId: number | null }) {
  const t = useT();
  const { mc, toast, libraryVersion } = useMc();
  const run = useAction();
  const [tracks, setTracks] = useState<Track[] | null>(null);
  const [filter, setFilter] = useState("");
  const [matching, setMatching] = useState(false);

  const load = useCallback(
    () =>
      mc.youtubePlaylistTracks(playlist.id).then(setTracks, (e) => {
        toast(errorText(t, String(e)));
        setTracks((x) => x ?? []);
      }),
    [mc, playlist.id, toast, t],
  );
  useEffect(() => {
    load();
    return mc.on("youtubeSync", () => load());
  }, [mc, load, libraryVersion]);

  const shown = useMemo(() => {
    const q = filter.trim().toLowerCase();
    if (!tracks || !q) return tracks ?? [];
    return tracks.filter((x) => (x.title + " " + x.artist + " " + (x.youtube?.channel ?? "")).toLowerCase().includes(q));
  }, [tracks, filter]);
  const playable = tracks?.some(isPlayable) ?? false;
  const play = (start: Track | null, shuffle: boolean | null) => run(mc.playYoutubePlaylist(playlist.id, start?.id ?? null, shuffle));

  const autoMatch = async () => {
    setMatching(true);
    try {
      const n = await mc.youtubeAutoMatch(playlist.id);
      toast(t("ytAutoMatched", { n }));
      await load();
    } catch (e) {
      toast(String(e));
    } finally {
      setMatching(false);
    }
  };

  return (
    <div className="mc-view">
      <div className="mc-toolbar">
        <button className="mc-icon-btn" onClick={onBack} aria-label={t("back")} title={t("back")}>
          <Icon name="back" />
        </button>
        <div className="mc-toolbar-title mc-ellipsis">{playlist.special === "likes" ? t("ytLikes") : playlist.title}</div>
        <span className="mc-muted">{tracks ? t("tracksCount", { n: tracks.length }) : ""}</span>
        <div className="mc-spacer" />
        <button className="mc-btn mc-primary" disabled={!playable} onClick={() => play(null, false)}>
          <Icon name="play" size={16} /> {t("playAll")}
        </button>
        <button className="mc-btn" disabled={!playable} onClick={() => play(null, true)}>
          <Icon name="shuffle" size={16} /> {t("shuffleAll")}
        </button>
        <button className="mc-btn" disabled={!tracks?.length || matching} title={t("ytAutoMatchHint")} onClick={autoMatch}>
          {matching ? "…" : t("ytAutoMatch")}
        </button>
      </div>
      {(tracks?.length ?? 0) > 12 && (
        <div className="mc-toolbar mc-toolbar-sub">
          <input className="mc-search" placeholder={t("ytFilter")} value={filter} onChange={(e) => setFilter(e.target.value)} />
          {playlist.hidden > 0 && <span className="mc-muted">{t("ytHidden", { n: playlist.hidden })}</span>}
        </div>
      )}
      {tracks === null && <p className="mc-empty mc-busy">…</p>}
      {tracks?.length === 0 && <p className="mc-empty">{t("emptyPlaylist")}</p>}
      <VirtualList
        count={shown.length}
        rowHeight={ROW}
        renderRow={(i) => {
          const tr = shown[i];
          const playing = tr.id === currentTrackId || (tr.youtube?.matchedId != null && tr.youtube.matchedId === currentTrackId);
          return (
            <TrackRow
              track={tr}
              active={playing}
              onPlay={isPlayable(tr) ? () => play(tr, null) : undefined}
              onFavorite={(u) => setTracks((ts) => ts?.map((x) => (x.id === u.id ? u : x)) ?? null)}
            />
          );
        }}
      />
    </div>
  );
}
