import { useEffect, useState, type FormEvent } from "react";
import type { AppIdentity, YtStatus, YtVideo } from "../api/types";
import { useMc, useT } from "./context";
import { fmtTime } from "./format";
import { Icon } from "./icons";
import { ExtLink } from "./YouTubeView";
import { errorText, safeThumb } from "./yt";

const CONSOLE = "https://console.cloud.google.com/";

/** Copies text, with a short "copied" toast. */
function CopyButton({ text }: { text: string }) {
  const t = useT();
  const { toast } = useMc();
  return (
    <button
      type="button"
      className="mc-icon-btn"
      aria-label={t("copy")}
      title={t("copy")}
      onClick={() =>
        navigator.clipboard?.writeText(text).then(
          () => toast(t("copied")),
          () => toast(text),
        )
      }
    >
      <Icon name="file" size={16} />
    </button>
  );
}

/**
 * One-time setup of the user's own Google project, step by step. Android needs the app's
 * package name and signing fingerprint there (shown with copy buttons); Windows needs the
 * client ID and secret entered below.
 */
export function YtGuide({ android }: { android: boolean }) {
  const t = useT();
  const { mc } = useMc();
  const [id, setId] = useState<AppIdentity | null>(null);
  useEffect(() => {
    if (android) mc.youtubeAppIdentity().then(setId, () => setId(null));
  }, [mc, android]);
  return (
    <ol className="mc-yt-steps">
      <li>
        {t("ytStep1")}{" "}
        <ExtLink href={CONSOLE}>console.cloud.google.com</ExtLink>
      </li>
      <li>{t("ytStep2")}</li>
      <li>{t("ytStep3")}</li>
      {android ? (
        <li>
          {t("ytStep4Android")}
          <dl className="mc-yt-ids">
            <dt>{t("ytPackage")}</dt>
            <dd>
              <code>{id?.package ?? "app.musiccore.standalone"}</code>
              <CopyButton text={id?.package ?? "app.musiccore.standalone"} />
            </dd>
            <dt>SHA-1</dt>
            <dd>
              <code>{id?.sha1 || "…"}</code>
              {id?.sha1 && <CopyButton text={id.sha1} />}
            </dd>
          </dl>
          {t("ytStep5Android")}
        </li>
      ) : (
        <li>{t("ytStep4Desktop")}</li>
      )}
    </ol>
  );
}

/** Desktop: enter (or forget) the client ID and secret of the user's Google project. */
export function YtClientForm({
  status,
  onStatus,
}: {
  status: YtStatus;
  onStatus: (s: YtStatus) => void;
}) {
  const t = useT();
  const { mc, toast } = useMc();
  const [id, setId] = useState("");
  const [secret, setSecret] = useState("");
  const [busy, setBusy] = useState(false);
  const save = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try {
      onStatus(await mc.youtubeSetClient(id.trim(), secret.trim() || null));
      setId("");
      setSecret("");
      toast(t("ytClientSaved"));
    } catch (err) {
      const m = String(err);
      toast(
        m === "badClientId"
          ? t("ytBadClientId")
          : m === "badClientSecret"
            ? t("ytBadClientSecret")
            : errorText(t, m),
      );
    } finally {
      setBusy(false);
    }
  };
  return (
    <form className="mc-yt-client" onSubmit={save}>
      <label>
        <span>{t("ytClientId")}</span>
        <input
          value={id}
          onChange={(e) => setId(e.target.value)}
          placeholder="123456789-abc….apps.googleusercontent.com"
          autoComplete="off"
          spellCheck={false}
        />
      </label>
      <label>
        <span>{t("ytClientSecret")}</span>
        <input
          type="password"
          value={secret}
          onChange={(e) => setSecret(e.target.value)}
          placeholder="GOCSPX-…"
          autoComplete="off"
          spellCheck={false}
        />
      </label>
      <div className="mc-row-inline">
        <button
          className="mc-btn mc-primary"
          type="submit"
          disabled={busy || !id.trim() || !secret.trim()}
        >
          {t("save")}
        </button>
        {status.customClient && (
          <button
            type="button"
            className="mc-btn"
            disabled={busy}
            onClick={() =>
              mc.youtubeSetClient(null).then(onStatus, (e) => toast(String(e)))
            }
          >
            {t("ytClientForget")}
          </button>
        )}
      </div>
    </form>
  );
}

/** Before the first sign-in on Windows: what it is for, the guide and the form. */
export function YtSetup({
  status,
  onStatus,
}: {
  status: YtStatus;
  onStatus: (s: YtStatus) => void;
}) {
  const t = useT();
  return (
    <div className="mc-pad mc-yt-setup">
      <h2>
        <span className="mc-src mc-src-youtube">{t("youtube")}</span>{" "}
        {t("ytSetupTitle")}
      </h2>
      <p>{t("ytSetupIntro")}</p>
      <YtGuide android={false} />
      <YtClientForm status={status} onStatus={onStatus} />
    </div>
  );
}

/** Search YouTube and play a result in the embedded player above. */
export function YtSearch({ onPlay }: { onPlay: (v: YtVideo) => void }) {
  const t = useT();
  const { mc, toast } = useMc();
  const [q, setQ] = useState("");
  const [busy, setBusy] = useState(false);
  const [results, setResults] = useState<YtVideo[] | null>(null);
  const search = async (e: FormEvent) => {
    e.preventDefault();
    if (!q.trim()) return;
    setBusy(true);
    try {
      setResults(await mc.youtubeSearch(q));
    } catch (err) {
      toast(errorText(t, String(err)));
    } finally {
      setBusy(false);
    }
  };
  return (
    <section className="mc-yt-search" aria-label={t("ytSearch")}>
      <form className="mc-inline-form" onSubmit={search}>
        <input
          type="search"
          placeholder={t("ytSearch")}
          aria-label={t("ytSearch")}
          value={q}
          onChange={(e) => setQ(e.target.value)}
        />
        <button className="mc-btn" type="submit" disabled={busy || !q.trim()}>
          <Icon name="search" size={16} /> {busy ? "…" : t("ytSearchGo")}
        </button>
      </form>
      {results && (
        <div className="mc-yt-results">
          {results.length === 0 && (
            <p className="mc-muted">{t("ytSearchNone")}</p>
          )}
          {results.map((v) => (
            <button
              key={v.videoId}
              className="mc-yt-result"
              onClick={() => onPlay(v)}
            >
              {safeThumb(v.thumb) ? (
                <img
                  src={safeThumb(v.thumb)}
                  alt=""
                  loading="lazy"
                  referrerPolicy="no-referrer"
                />
              ) : (
                <span />
              )}
              <span className="mc-yt-result-text">
                <span className="mc-yt-result-title">{v.title}</span>
                <span className="mc-muted">
                  {v.channel}
                  {v.durationMs ? " · " + fmtTime(v.durationMs) : ""}
                </span>
              </span>
              <Icon name="play" size={18} />
            </button>
          ))}
          {results.length > 0 && (
            <button
              className="mc-btn mc-yt-results-close"
              onClick={() => setResults(null)}
            >
              {t("close")}
            </button>
          )}
        </div>
      )}
      <p className="mc-muted mc-small">{t("ytSearchQuota")}</p>
    </section>
  );
}
