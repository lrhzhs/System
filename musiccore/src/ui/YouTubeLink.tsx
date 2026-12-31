import { useEffect, useRef, useState } from "react";
import { linkEmbedUrl } from "./YouTubeDock";
import { useMc, useT } from "./context";
import { usePlayer } from "./hooks";
import { Icon } from "./icons";
import { parseYouTubeLink, type YtLink } from "./yt";

const RECENT_KEY = "musiccore.ytLinks";
const RECENT_MAX = 8;
/** Recent links are forgotten after 30 days, like the rest of MusicCore's YouTube data. */
const RECENT_DAYS = 30;

type Recent = YtLink & { at: number };

function loadRecent(): Recent[] {
  try {
    const v = JSON.parse(localStorage.getItem(RECENT_KEY) ?? "[]") as Recent[];
    const cut = Date.now() - RECENT_DAYS * 864e5;
    return Array.isArray(v) ? v.filter((r) => r && r.at > cut && (r.video || r.list)) : [];
  } catch {
    return [];
  }
}

function saveRecent(link: YtLink): Recent[] {
  const same = (r: YtLink) => r.video === link.video && r.list === link.list;
  const next = [{ ...link, start: 0, at: Date.now() }, ...loadRecent().filter((r) => !same(r))].slice(0, RECENT_MAX);
  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(next));
  } catch {
    /* storage full or off: the list is only a convenience */
  }
  return next;
}

/**
 * Plays a pasted YouTube video or playlist link in YouTube's official embedded player.
 * Needs no Google sign-in. The player is visible while it plays (YouTube's rule) and stops
 * when this view is left. MusicCore's own playback pauses when a link starts, and the link
 * pauses when MusicCore plays again.
 */
export function YouTubeLinkPlayer({ request }: { request?: { video: string; nonce: number } | null } = {}) {
  const t = useT();
  const { mc, toast } = useMc();
  const snap = usePlayer(mc);
  const [text, setText] = useState("");
  const [link, setLink] = useState<YtLink | null>(null);
  const [recent, setRecent] = useState<Recent[]>(loadRecent);
  const frame = useRef<HTMLIFrameElement>(null);

  // MusicCore started playing (a song, a video in the queue): pause the link player.
  const status = snap?.status;
  useEffect(() => {
    if (status === "playing" && link) {
      frame.current?.contentWindow?.postMessage(JSON.stringify({ event: "command", func: "pauseVideo", args: [] }), "*");
    }
  }, [status, link]);

  const play = (l: YtLink) => {
    if (snap?.status === "playing") mc.pause().catch(() => {});
    setLink(l);
    setRecent(saveRecent(l));
    setText("");
  };

  // A search result was picked: play it here.
  useEffect(() => {
    if (request) play({ video: request.video, list: null, start: 0 });
  }, [request?.nonce]); // eslint-disable-line react-hooks/exhaustive-deps

  return (
    <section className="mc-ytlink" aria-label={t("ytLinkTitle")}>
      <form
        className="mc-inline-form"
        onSubmit={(e) => {
          e.preventDefault();
          const l = parseYouTubeLink(text);
          if (l) play(l);
          else toast(t("ytLinkBad"));
        }}
      >
        <input
          type="url"
          inputMode="url"
          placeholder={t("ytLinkTitle") + " – https://youtu.be/…"}
          aria-label={t("ytLinkTitle")}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
        <button className="mc-btn mc-primary" type="submit" disabled={!text.trim()}>
          <Icon name="play" size={16} /> {t("ytLinkPlay")}
        </button>
      </form>
      {link ? (
        <div className="mc-ytlink-player">
          <iframe
            ref={frame}
            key={(link.video ?? "") + "/" + (link.list ?? "")}
            src={linkEmbedUrl(link)}
            title={t("ytPlayer")}
            allow="autoplay; encrypted-media; picture-in-picture; fullscreen"
            referrerPolicy="strict-origin-when-cross-origin"
            allowFullScreen
          />
          <button className="mc-icon-btn mc-ytlink-close" aria-label={t("ytLinkClose")} title={t("ytLinkClose")} onClick={() => setLink(null)}>
            <Icon name="close" size={18} />
          </button>
        </div>
      ) : (
        <p className="mc-muted">{t("ytLinkHint")}</p>
      )}
      {recent.length > 0 && (
        <div className="mc-ytlink-recent">
          <span className="mc-muted">{t("ytLinkRecent")}</span>
          <div className="mc-ytlink-chips">
            {recent.map((r) => (
              <button key={(r.video ?? "") + "/" + (r.list ?? "")} className="mc-ytlink-chip" onClick={() => play(r)}>
                {r.video ? <img src={`https://i.ytimg.com/vi/${encodeURIComponent(r.video)}/default.jpg`} alt="" loading="lazy" /> : <Icon name="lyrics" size={20} />}
                <span>{r.video ? t("ytLinkVideo") : t("ytLinkPlaylist")}</span>
              </button>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
