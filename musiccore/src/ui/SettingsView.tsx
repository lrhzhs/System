import { useEffect, useState } from "react";
import type { YtStatus, ApiInfo, EqSettings, Folder, LyricsSettingsView, PlayerSnapshot, ScanProgress, ScanReport } from "../api/types";
import { locale, type Lang } from "../i18n";
import { useAction, useMc, useT } from "./context";
import { useDebounced } from "./hooks";
import { useGetMusic } from "./GetMusic";
import { Icon } from "./icons";
import { ExtLink } from "./YouTubeView";
import { FocusSection } from "./FocusSection";
import { SyncSection } from "./SyncSection";
import { setSwipeEnabled, useSwipeEnabled } from "./swipe";
import { Logo } from "./Logo";
import { GOOGLE_PERMISSIONS, GOOGLE_PRIVACY, YT_TERMS } from "./yt";

const BANDS = ["31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"];
const PRESETS: Record<string, number[]> = {
  flat: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  bass: [6, 5, 4, 2, 0, 0, 0, 0, 0, 0],
  treble: [0, 0, 0, 0, 0, 0, 2, 4, 5, 6],
  vocal: [-2, -2, -1, 1, 3, 3, 2, 1, 0, -1],
  loudness: [5, 4, 1, 0, -1, 0, 0, 1, 4, 5],
  focus: [-3, -2, 0, 0, 1, 1, 0, -1, -2, -3],
};
const PRESET_KEYS = {
  flat: "presetFlat",
  bass: "presetBass",
  treble: "presetTreble",
  vocal: "presetVocal",
  loudness: "presetLoudness",
  focus: "presetFocus",
} as const;

export function SettingsView({
  snap,
  langControlled,
  onLang,
}: {
  snap: PlayerSnapshot | null;
  langControlled: boolean;
  onLang: (l: Lang) => void;
}) {
  const t = useT();
  const { lang } = useMc();
  return (
    <div className="mc-view mc-scroll mc-settings">
      <FoldersSection />
      <EqSection snap={snap} />
      <SleepSection snap={snap} />
      <AutoplaySection snap={snap} />
      <GesturesSection />
      <FocusSection />
      <LyricsSection />
      <SyncSection />
      <YouTubeSection />
      {!langControlled && (
        <section>
          <h3>{t("language")}</h3>
          <div className="mc-seg">
            {(["de", "en"] as Lang[]).map((l) => (
              <button key={l} className={lang === l ? "on" : ""} onClick={() => onLang(l)}>
                {l === "de" ? "Deutsch" : "English"}
              </button>
            ))}
          </div>
        </section>
      )}
      <AboutSection />
    </div>
  );
}

function FoldersSection() {
  const t = useT();
  const { mc, toast, bumpLibrary } = useMc();
  const run = useAction();
  const [info, setInfo] = useState<ApiInfo | null>(null);
  const [folders, setFolders] = useState<Folder[]>([]);
  const [manual, setManual] = useState("");
  const [phoneDirs, setPhoneDirs] = useState<string[] | null>(null);
  const [permission, setPermission] = useState<boolean | null>(null);
  const [progress, setProgress] = useState<ScanProgress | null>(null);
  const [report, setReport] = useState<ScanReport | null>(null);
  const android = info?.platform === "android";
  const getMusic = useGetMusic();

  const reload = () => mc.listFolders().then(setFolders, (e) => toast(String(e)));
  useEffect(() => {
    mc.info().then(setInfo, () => {});
    reload();
    const a = mc.on("scan", (p) => setProgress(p));
    const b = mc.on("scanDone", (r) => {
      setProgress(null);
      setReport(r);
      reload();
      bumpLibrary();
    });
    return () => {
      a();
      b();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mc]);

  const loadPhoneDirs = async () => {
    const ok = await mc.requestAudioPermission();
    setPermission(ok);
    if (ok) setPhoneDirs(await mc.androidAudioDirs());
  };
  useEffect(() => {
    if (android) loadPhoneDirs().catch((e) => toast(String(e)));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [android]);

  const add = (path: string) =>
    run(
      mc
        .addFolder(path)
        .then(() => reload())
        .then(() => mc.scan()),
    );

  return (
    <section>
      <h3>{t("folders")}</h3>
      {folders.map((f) => (
        <div key={f.id} className="mc-folder">
          <Icon name="folder" size={18} />
          <span className="mc-folder-path" title={f.path}>
            {/* LRM marks keep slashes in place while the start is cut off with "…". */}
            {"\u200e" + f.path + "\u200e"}
          </span>
          <span className="mc-muted">{t("tracksCount", { n: f.tracks })}</span>
          <button className="mc-icon-btn" aria-label={t("remove")} title={t("remove")} onClick={() => run(mc.removeFolder(f.id).then(reload).then(bumpLibrary))}>
            <Icon name="close" size={16} />
          </button>
        </div>
      ))}
      {android && permission === false && (
        <p className="mc-note">
          {t("permissionNeeded")}{" "}
          <button className="mc-btn" onClick={() => loadPhoneDirs().catch((e) => toast(String(e)))}>
            {t("grant")}
          </button>
        </p>
      )}
      {android && phoneDirs && phoneDirs.some((d) => !folders.some((f) => f.path === d)) && (
        <div className="mc-suggest">
          <div className="mc-muted">{t("phoneFolders")}</div>
          {phoneDirs
            .filter((d) => !folders.some((f) => f.path === d))
            .map((d) => (
              <button key={d} className="mc-chip" onClick={() => add(d)}>
                + {d.replace(/^\/storage\/emulated\/0\//, "")}
              </button>
            ))}
        </div>
      )}
      <div className="mc-folder-actions">
        {android && (
          <button className="mc-btn mc-primary" disabled={getMusic.busy} onClick={getMusic.findPhone}>
            <Icon name="search" size={16} /> {t("findPhoneMusic")}
          </button>
        )}
        <button className={"mc-btn" + (android ? "" : " mc-primary")} disabled={getMusic.busy} onClick={getMusic.choose}>
          <Icon name="plus" size={16} /> {t(android ? "chooseFolder" : "addFolder")}
        </button>
      </div>
      <div className="mc-row-inline">
        <form
          className="mc-inline-form"
          onSubmit={(e) => {
            e.preventDefault();
            if (manual.trim()) add(manual.trim());
            setManual("");
          }}
        >
          <input placeholder={t("folderPath")} value={manual} onChange={(e) => setManual(e.target.value)} />
          <button className="mc-btn" type="submit" disabled={!manual.trim()}>
            {t("add")}
          </button>
        </form>
        {progress ? (
          <button className="mc-btn" onClick={() => run(mc.cancelScan())}>
            {t("stop")}
          </button>
        ) : (
          <button className="mc-btn" disabled={!folders.length} onClick={() => (setReport(null), run(mc.scan()))}>
            {t("scanNow")}
          </button>
        )}
      </div>
      {progress && <p className="mc-muted">{t("scanning", { seen: progress.seen, changed: progress.changed })}</p>}
      {report && (
        <p className="mc-muted">
          {t("scanDone", { added: report.added, updated: report.updated, removed: report.removed })}
          {report.errors.length > 0 && (
            <span title={report.errors.join("\n")}> · {t("scanErrors", { n: report.errors.length })}</span>
          )}
        </p>
      )}
    </section>
  );
}

export function EqSection({ snap }: { snap: PlayerSnapshot | null }) {
  const t = useT();
  const { mc, toast } = useMc();
  const [eq, setEq] = useState<EqSettings | null>(null);
  useEffect(() => {
    if (snap && !eq) setEq(snap.eq);
  }, [snap, eq]);
  const push = useDebounced((e: EqSettings) => mc.setEq(e).catch((err) => toast(String(err))), 150);
  if (!eq) return null;
  const update = (e: EqSettings) => {
    setEq(e);
    push(e);
  };
  return (
    <section>
      <h3>
        {t("equalizer")}
        <label className="mc-switch">
          <input type="checkbox" checked={eq.enabled} onChange={(e) => update({ ...eq, enabled: e.target.checked })} /> {t("enabled")}
        </label>
      </h3>
      <div className="mc-row-inline">
        <span className="mc-muted">{t("preset")}</span>
        {Object.entries(PRESETS).map(([k, gains]) => (
          <button
            key={k}
            className={"mc-chip" + (eq.gains.every((g, i) => g === gains[i]) ? " on" : "")}
            onClick={() => update({ enabled: k !== "flat", gains: [...gains], preamp: -Math.max(0, ...gains) / 2 })}
          >
            {t(PRESET_KEYS[k as keyof typeof PRESET_KEYS])}
          </button>
        ))}
      </div>
      <div className={"mc-eq" + (eq.enabled ? "" : " off")}>
        {eq.gains.map((g, i) => (
          <label key={i} className="mc-eq-band">
            <span className="mc-eq-val">{g > 0 ? "+" + g : g}</span>
            <span className="mc-eq-slot">
              <input
                type="range"
                min={-12}
                max={12}
                step={1}
                value={g}
                aria-label={BANDS[i] + " Hz"}
                onChange={(e) => {
                  const gains = [...eq.gains];
                  gains[i] = Number(e.target.value);
                  update({ ...eq, gains });
                }}
              />
            </span>
            <span className="mc-eq-hz">{BANDS[i]}</span>
          </label>
        ))}
      </div>
      <label className="mc-row-inline">
        <span className="mc-muted">{t("preamp")}</span>
        <input type="range" min={-12} max={6} step={1} value={eq.preamp} onChange={(e) => update({ ...eq, preamp: Number(e.target.value) })} />
        <span className="mc-muted">{eq.preamp} dB</span>
      </label>
    </section>
  );
}

function AutoplaySection({ snap }: { snap: PlayerSnapshot | null }) {
  const t = useT();
  const { mc } = useMc();
  const run = useAction();
  return (
    <section>
      <h3>
        <Icon name="playlistAdd" size={16} /> {t("autoplay")}
        <label className="mc-switch">
          <input type="checkbox" checked={snap?.autoplay ?? true} onChange={(e) => run(mc.setAutoplay(e.target.checked))} /> {t("enabled")}
        </label>
      </h3>
      <p className="mc-muted">{t("autoplayHelp")}</p>
    </section>
  );
}

function GesturesSection() {
  const t = useT();
  const on = useSwipeEnabled();
  return (
    <section>
      <h3>
        <Icon name="swipe" size={16} /> {t("gestures")}
        <label className="mc-switch">
          <input type="checkbox" checked={on} onChange={(e) => setSwipeEnabled(e.target.checked)} /> {t("gesturesOn")}
        </label>
      </h3>
      <p className="mc-muted">{t("gesturesHelp")}</p>
    </section>
  );
}

export function SleepSection({ snap }: { snap: PlayerSnapshot | null }) {
  const t = useT();
  const { mc, lang } = useMc();
  const run = useAction();
  const s = snap?.sleep ?? null;
  return (
    <section>
      <h3>
        <Icon name="moon" size={16} /> {t("sleepTimer")}
      </h3>
      <div className="mc-row-inline">
        <button className={"mc-chip" + (!s ? " on" : "")} onClick={() => run(mc.setSleepTimer(null))}>
          {t("sleepOff")}
        </button>
        {[15, 30, 45, 60, 90].map((n) => (
          <button key={n} className="mc-chip" onClick={() => run(mc.setSleepTimer(n))}>
            {t("sleepMinutes", { n })}
          </button>
        ))}
        <button className={"mc-chip" + (s?.endOfTrack ? " on" : "")} onClick={() => run(mc.setSleepTimer(null, true))}>
          {t("sleepEndOfTrack")}
        </button>
      </div>
      {s && (
        <p className="mc-muted">
          {s.endOfTrack
            ? t("sleepActiveEot")
            : t("sleepActive", { time: new Date(s.endsAt ?? 0).toLocaleTimeString(locale(lang), { hour: "2-digit", minute: "2-digit" }) })}
        </p>
      )}
    </section>
  );
}

function AboutSection() {
  const t = useT();
  const { mc } = useMc();
  const [info, setInfo] = useState<ApiInfo | null>(null);
  useEffect(() => {
    mc.info().then(setInfo, () => {});
  }, [mc]);
  return (
    <section>
      <h3>{t("about")}</h3>
      <div className="mc-about">
        <Logo size={88} />
        <div>
          <p className="mc-about-name">
            Music<b>Core</b>
          </p>
          <p className="mc-muted">{info ? t("apiVersion", { v: info.apiVersion, platform: info.platform }) : ""}</p>
        </div>
      </div>
      <p className="mc-muted">{t("privacy")}</p>
    </section>
  );
}

/** What MusicCore does with YouTube, and where to remove access. */
function YouTubeSection() {
  const t = useT();
  const { mc, lang } = useMc();
  const [s, setS] = useState<YtStatus | null>(null);
  useEffect(() => {
    const load = () => mc.youtubeStatus().then(setS, () => {});
    load();
    return mc.on("youtubeSync", load);
  }, [mc]);
  return (
    <section>
      <h3>{t("ytPrivacyTitle")}</h3>
      {s && !s.configured ? (
        <p className="mc-muted">{t("ytNotConfigured")}</p>
      ) : (
        <p className="mc-muted">
          {s?.signedIn ? t("ytSignedInAs", { name: s.channel || "—" }) : t("ytIntro")}
          {s?.signedIn && s.lastSync ? " · " + t("ytLastSync", { when: new Date(s.lastSync).toLocaleDateString(locale(lang)) }) : ""}
        </p>
      )}
      <ul className="mc-yt-points mc-muted">
        <li>{t("ytWhat1")}</li>
        <li>{t("ytWhat2")}</li>
        <li>{t("ytWhat3")}</li>
        <li>{t("ytWhat4")}</li>
        {s?.configured && <li>{t(s.secureStorage ? "ytSecure" : "ytNotSecure")}</li>}
      </ul>
      <p className="mc-muted">
        {t("ytApiNote")} <ExtLink href={YT_TERMS}>{t("ytTerms")}</ExtLink> · <ExtLink href={GOOGLE_PRIVACY}>{t("ytPrivacy")}</ExtLink> ·{" "}
        <ExtLink href={GOOGLE_PERMISSIONS}>{t("ytRevoke")}</ExtLink>
      </p>
    </section>
  );
}

const WHISPER_MODELS = ["tiny", "base", "small", "medium", "large-v3"];

function LyricsSection() {
  const t = useT();
  const { mc, toast } = useMc();
  const [s, setS] = useState<LyricsSettingsView | null>(null);
  useEffect(() => {
    mc.getLyricsSettings().then(setS, (e) => toast(String(e)));
  }, [mc, toast]);
  const push = useDebounced((v: LyricsSettingsView) => mc.setLyricsSettings(v).catch((e) => toast(String(e))), 400);
  if (!s) return null;
  const update = (patch: Partial<LyricsSettingsView>) => {
    const v = { ...s, ...patch };
    setS(v);
    push(v);
  };
  return (
    <section>
      <h3>
        <Icon name="lyrics" size={16} /> {t("lyrics")}
      </h3>
      <label className="mc-check">
        <input type="checkbox" checked={s.online} onChange={(e) => update({ online: e.target.checked })} />
        <span>
          {t("lyricsOnline")}
          <span className="mc-muted mc-block">{t("lyricsOnlineHint")}</span>
        </span>
      </label>
      <label className="mc-field">
        <span>{t("acoustidKey")}</span>
        <input
          value={s.acoustidKey}
          onChange={(e) => update({ acoustidKey: e.target.value })}
          autoComplete="off"
          spellCheck={false}
          placeholder={s.builtinAcoustidKey ? "—" : ""}
        />
        <span className="mc-muted mc-block">{s.builtinAcoustidKey ? t("acoustidBuiltin") : t("acoustidKeyHint")}</span>
      </label>
      <label className="mc-check">
        <input
          type="checkbox"
          disabled={!s.transcriptionSupported}
          checked={s.whisperEnabled && s.transcriptionSupported}
          onChange={(e) => update({ whisperEnabled: e.target.checked })}
        />
        <span>
          {t("whisper")}
          <span className="mc-muted mc-block">{s.transcriptionSupported ? t("whisperHint") : t("desktopOnly")}</span>
        </span>
      </label>
      {s.whisperEnabled && s.transcriptionSupported && (
        <div className="mc-row-inline mc-indent">
          <label className="mc-field">
            <span>{t("whisperCommand")}</span>
            <input value={s.whisperCommand} spellCheck={false} onChange={(e) => update({ whisperCommand: e.target.value })} />
          </label>
          <label className="mc-field">
            <span>{t("whisperModel")}</span>
            <select className="mc-select" value={s.whisperModel} onChange={(e) => update({ whisperModel: e.target.value })}>
              {(WHISPER_MODELS.includes(s.whisperModel) ? WHISPER_MODELS : [s.whisperModel, ...WHISPER_MODELS]).map((m) => (
                <option key={m}>{m}</option>
              ))}
            </select>
          </label>
          <label className="mc-field">
            <span>{t("whisperLanguage")}</span>
            <input value={s.whisperLanguage} size={6} placeholder="de, en …" onChange={(e) => update({ whisperLanguage: e.target.value })} />
          </label>
        </div>
      )}
      <p className="mc-muted">{t("lyricsCopyright")}</p>
    </section>
  );
}
