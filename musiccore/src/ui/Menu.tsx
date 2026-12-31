import { createContext, useContext, useEffect, useLayoutEffect, useRef, useState } from "react";
import type { Playlist, Track } from "../api/types";
import { useAction, useMc, useT } from "./context";
import { errorText, isPlayable, queueId, watchUrl } from "./yt";

type Open = (track: Track, anchor: HTMLElement) => void;
export const MenuCtx = createContext<Open>(() => {});
export const useMenu = () => useContext(MenuCtx);

/** Song actions: play next, add to queue, add to (new) playlist. One instance per panel. */
export function MenuLayer({
  state,
  close,
  onIdentify,
  onMatch,
}: {
  state: { track: Track; rect: DOMRect } | null;
  close: () => void;
  onIdentify?: (t: Track) => void;
  /** YouTube videos: link to a local file. */
  onMatch?: (t: Track) => void;
}) {
  const t = useT();
  const { mc, toast, bumpLibrary } = useMc();
  const run = useAction();
  const [playlists, setPlaylists] = useState<Playlist[] | null>(null);
  const [naming, setNaming] = useState(false);
  const [name, setName] = useState("");
  const ref = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState<{ left: number; top: number }>({ left: 0, top: 0 });

  useEffect(() => {
    setPlaylists(null);
    setNaming(false);
    setName("");
  }, [state]);

  useLayoutEffect(() => {
    if (!state || !ref.current) return;
    const m = ref.current.getBoundingClientRect();
    const left = Math.max(8, Math.min(state.rect.right - m.width, window.innerWidth - m.width - 8));
    const below = state.rect.bottom + 4;
    const top = below + m.height > window.innerHeight - 8 ? Math.max(8, state.rect.top - m.height - 4) : below;
    setPos({ left, top });
  }, [state, playlists, naming]);

  useEffect(() => {
    if (!state) return;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && close();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [state, close]);

  if (!state) return null;
  const { track } = state;
  const yt = track.youtube;
  const addTo = (p: Playlist) => {
    run(mc.addToPlaylist(p.id, [track.id]).then(() => {
      toast(`${track.title} → ${p.name}`);
      bumpLibrary();
    }));
    close();
  };
  return (
    <div className="mc-menu-backdrop" onMouseDown={close}>
      <div ref={ref} className="mc-menu" style={pos} onMouseDown={(e) => e.stopPropagation()} role="menu">
        <div className="mc-menu-head">{track.title}</div>
        {isPlayable(track) && (
          <>
            <button role="menuitem" onClick={() => (run(mc.enqueue([queueId(track)], true)), close())}>
              {t("playNext")}
            </button>
            <button role="menuitem" onClick={() => (run(mc.enqueue([queueId(track)], false)), close())}>
              {t("addToQueue")}
            </button>
          </>
        )}
        {yt && onMatch && (
          <button role="menuitem" onClick={() => (onMatch(track), close())}>
            {t("ytMatch")}
          </button>
        )}
        {yt?.matchedId != null && (
          <button
            role="menuitem"
            onClick={() => {
              mc.youtubeSetMatch(track.id, null).then(
                () => (toast(t("ytUnmatch")), bumpLibrary()),
                (e) => toast(String(e)),
              );
              close();
            }}
          >
            {t("ytUnmatch")}
          </button>
        )}
        {yt && (
          <button role="menuitem" onClick={() => (mc.openExternal(watchUrl(yt.videoId)).catch((e) => toast(errorText(t, String(e)))), close())}>
            {t("ytOpen")}
          </button>
        )}
        {onIdentify && !yt && (
          <button role="menuitem" onClick={() => (onIdentify(track), close())}>
            {t("identify")}
          </button>
        )}
        {playlists === null ? (
          <button role="menuitem" onClick={() => mc.listPlaylists().then(setPlaylists, (e) => toast(String(e)))}>
            {t("addToPlaylist")} …
          </button>
        ) : (
          <>
            <div className="mc-menu-sep">{t("addToPlaylist")}</div>
            {playlists.map((p) => (
              <button key={p.id} role="menuitem" className="mc-menu-indent" onClick={() => addTo(p)}>
                {p.name}
              </button>
            ))}
            {naming ? (
              <form
                className="mc-menu-form"
                onSubmit={(e) => {
                  e.preventDefault();
                  if (!name.trim()) return;
                  mc.createPlaylist(name.trim()).then(addTo, (err) => toast(String(err)));
                }}
              >
                <input autoFocus placeholder={t("playlistName")} value={name} onChange={(e) => setName(e.target.value)} />
                <button type="submit" className="mc-btn mc-primary">
                  {t("create")}
                </button>
              </form>
            ) : (
              <button role="menuitem" className="mc-menu-indent" onClick={() => setNaming(true)}>
                + {t("newPlaylist")}
              </button>
            )}
          </>
        )}
      </div>
    </div>
  );
}
