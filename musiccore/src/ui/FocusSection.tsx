import { useEffect, useState } from "react";
import type { FocusAction, FocusRule, FocusSettings, FocusStatus, Playlist, PlaylistRef, SessionType, YtPlaylistRow } from "../api/types";
import { locale, type TextKey } from "../i18n";
import { useAction, useMc, useT } from "./context";
import { useDebounced } from "./hooks";

const SESSIONS: SessionType[] = ["focus", "review", "break", "longBreak"];
const ACTIONS: FocusAction[] = ["play", "continue", "lower", "pause", "nothing"];
export const SESSION_KEYS: Record<SessionType, TextKey> = {
  focus: "focusSessFocus",
  review: "focusSessReview",
  break: "focusSessBreak",
  longBreak: "focusSessLongBreak",
};
const ACTION_KEYS: Record<FocusAction, TextKey> = {
  play: "focusActPlay",
  continue: "focusActContinue",
  lower: "focusActLower",
  pause: "focusActPause",
  nothing: "focusActNothing",
};

const refKey = (p: PlaylistRef | null) => (p ? `${p.kind}:${p.id}` : "");

/** Settings → Focus mode: what the music does in FocusForest's sessions. */
export function FocusSection() {
  const t = useT();
  const { mc, lang } = useMc();
  const run = useAction();
  const [s, setS] = useState<FocusSettings | null>(null);
  const [st, setSt] = useState<FocusStatus | null>(null);
  const [local, setLocal] = useState<Playlist[]>([]);
  const [yt, setYt] = useState<YtPlaylistRow[]>([]);
  const push = useDebounced((n: FocusSettings) => run(mc.setFocusSettings(n).then(setSt)), 300);

  useEffect(() => {
    mc.focusSettings().then(setS, () => {});
    mc.focusStatus().then(setSt, () => {});
    mc.listPlaylists().then(setLocal, () => {});
    mc.youtubePlaylists().then(setYt, () => setYt([]));
    const a = mc.on("focus", setSt);
    // Settings may arrive from another device.
    const b = mc.on("sync", (x) => !x.running && mc.focusSettings().then(setS, () => {}));
    return () => {
      a();
      b();
    };
  }, [mc]);

  if (!s) return null;
  const update = (n: FocusSettings) => {
    setS(n);
    push(n);
  };
  const setRule = (k: SessionType, r: Partial<FocusRule>) => update({ ...s, [k]: { ...s[k], ...r } });
  const options: PlaylistRef[] = [
    ...local.map((p) => ({ kind: "local" as const, id: p.id, name: p.name })),
    ...yt.map((p) => ({ kind: "youtube" as const, id: p.id, name: p.title })),
  ];
  const usesLower = SESSIONS.some((k) => s[k].action === "lower");

  return (
    <section className="mc-focus">
      <h3>
        {t("focusMode")}
        <label className="mc-switch">
          <input type="checkbox" checked={s.enabled} onChange={(e) => update({ ...s, enabled: e.target.checked })} /> {t("enabled")}
        </label>
      </h3>
      <p className="mc-muted">{t("focusIntro")}</p>
      <p className="mc-focus-now" aria-live="polite">
        {st?.session ? (
          <>
            <b>{t(SESSION_KEYS[st.session])}</b>
            {st.paused && " · " + t("focusPaused")}
            {st.label && " · " + st.label}
            {st.playlist && " · ♪ " + st.playlist.name}
            {st.lowered && " · " + t("focusLowered")}
          </>
        ) : (
          <span className="mc-muted">{t("focusNoSession")}</span>
        )}
      </p>
      <div className={"mc-focus-rules" + (s.enabled ? "" : " off")}>
        {SESSIONS.map((k) => {
          const r = s[k];
          const last = st?.last[k];
          const known = !r.playlist || options.some((o) => refKey(o) === refKey(r.playlist));
          return (
            <div key={k} className="mc-focus-rule">
              <span className="mc-focus-sess">{t(SESSION_KEYS[k])}</span>
              <select
                className="mc-select"
                aria-label={t(SESSION_KEYS[k]) + ": " + t("focusWhat")}
                value={r.action}
                onChange={(e) => setRule(k, { action: e.target.value as FocusAction })}
              >
                {ACTIONS.map((a) => (
                  <option key={a} value={a}>
                    {t(ACTION_KEYS[a])}
                  </option>
                ))}
              </select>
              {r.action === "play" && (
                <>
                  <select
                    className="mc-select mc-focus-pl"
                    aria-label={t(SESSION_KEYS[k]) + ": " + t("focusPlaylist")}
                    value={refKey(r.playlist)}
                    onChange={(e) => setRule(k, { playlist: options.find((o) => refKey(o) === e.target.value) ?? null })}
                  >
                    <option value="">{last ? t("focusLastUsedName", { name: last.name }) : t("focusLastUsed")}</option>
                    {!known && r.playlist && <option value={refKey(r.playlist)}>{r.playlist.name || t("focusGone")}</option>}
                    {local.length > 0 && (
                      <optgroup label={t("playlists")}>
                        {options
                          .filter((o) => o.kind === "local")
                          .map((o) => (
                            <option key={refKey(o)} value={refKey(o)}>
                              {o.name}
                            </option>
                          ))}
                      </optgroup>
                    )}
                    {yt.length > 0 && (
                      <optgroup label="YouTube">
                        {options
                          .filter((o) => o.kind === "youtube")
                          .map((o) => (
                            <option key={refKey(o)} value={refKey(o)}>
                              {o.name}
                            </option>
                          ))}
                      </optgroup>
                    )}
                  </select>
                  <label className="mc-muted mc-focus-shuffle">
                    <input type="checkbox" checked={r.shuffle} onChange={(e) => setRule(k, { shuffle: e.target.checked })} /> {t("shuffle")}
                  </label>
                </>
              )}
            </div>
          );
        })}
      </div>
      {usesLower && (
        <label className="mc-row-inline">
          <span className="mc-muted">{t("focusLowerTo")}</span>
          <input
            type="range"
            min={5}
            max={90}
            step={5}
            value={Math.round(s.lowerTo * 100)}
            onChange={(e) => update({ ...s, lowerTo: Number(e.target.value) / 100 })}
          />
          <span className="mc-muted">{Math.round(s.lowerTo * 100)} %</span>
        </label>
      )}
      <label className="mc-row-inline">
        <span className="mc-muted">{t("focusFade")}</span>
        <input type="range" min={0} max={10000} step={500} value={s.fadeMs} onChange={(e) => update({ ...s, fadeMs: Number(e.target.value) })} />
        <span className="mc-muted">{(s.fadeMs / 1000).toLocaleString(locale(lang))} s</span>
      </label>
      <label className="mc-focus-check">
        <input type="checkbox" checked={s.resume} onChange={(e) => update({ ...s, resume: e.target.checked })} />
        <span>{t("focusResume")}</span>
      </label>
    </section>
  );
}
