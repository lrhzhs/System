import { useEffect, useState } from "react";
import type { RemoteCommand, RemoteNow, SyncStatus } from "../api/types";
import { locale } from "../i18n";
import { useMc, useT } from "./context";
import { fmtTime } from "./format";
import { Icon } from "./icons";

/** A device that has not written for this long while "playing" is probably off. */
const QUIET_MS = 3 * 60_000;

function positionNow(d: RemoteNow, now: number): number {
  if (d.status !== "playing") return d.positionMs;
  const p = d.positionMs + Math.max(0, now - d.at);
  return d.durationMs > 0 ? Math.min(p, d.durationMs) : p;
}

/** What plays on the other devices (same Nextcloud), with remote control and "continue here". */
export function DevicesView() {
  const t = useT();
  const { mc, lang, toast } = useMc();
  const [sync, setSync] = useState<SyncStatus | null>(null);
  const [devices, setDevices] = useState<RemoteNow[] | null>(null);
  const [now, setNow] = useState(Date.now());

  useEffect(() => {
    mc.syncStatus().then(setSync, () => {});
    mc.remoteDevices().then(setDevices, () => setDevices([]));
    mc.remoteWatch(true).catch(() => {});
    const a = mc.on("remote", setDevices);
    const b = mc.on("sync", setSync);
    const tick = window.setInterval(() => setNow(Date.now()), 1000);
    return () => {
      a();
      b();
      window.clearInterval(tick);
      mc.remoteWatch(false).catch(() => {});
    };
  }, [mc]);

  const send = (d: RemoteNow, cmd: RemoteCommand) =>
    mc.remoteCommand(d.id, cmd).then(
      () => toast(t("remoteSent")),
      (e) => toast(String(e)),
    );
  const playHere = (d: RemoteNow) =>
    mc.remotePlayHere(d.id).catch((e) => {
      const m = String(e);
      toast(m.includes("remoteNotHere") ? t("notHere") : m.includes("remoteGone") ? t("remoteGone") : m);
    });
  const when = (ms: number) => new Date(ms).toLocaleTimeString(locale(lang), { hour: "2-digit", minute: "2-digit" });

  if (sync && !sync.configured)
    return (
      <div className="mc-view mc-pad">
        <p className="mc-note">{t("devicesNoSync")}</p>
      </div>
    );

  return (
    <div className="mc-view mc-scroll mc-pad">
      <p className="mc-muted">{t("devicesIntro")}</p>
      {devices?.length === 0 && <p className="mc-empty">{t("devicesNone")}</p>}
      {devices?.map((d) => {
        const quiet = d.status === "playing" && now - d.at > QUIET_MS && now - d.at > d.durationMs - d.positionMs;
        const pos = positionNow(d, now);
        const has = d.uid != null && d.title !== "";
        return (
          <section key={d.id} className="mc-device">
            <header className="mc-device-head">
              <Icon name={d.platform === "android" ? "phone" : "computer"} size={20} />
              <b className="mc-ellipsis">{d.name}</b>
              <span className={"mc-device-status" + (d.status === "playing" && !quiet ? " on" : "")}>
                {quiet ? t("deviceQuiet", { when: when(d.at) }) : t(d.status === "playing" ? "devicePlaying" : d.status === "paused" ? "devicePaused" : "deviceStopped")}
              </span>
            </header>
            {has && (
              <>
                <div className="mc-device-title mc-ellipsis">{d.title}</div>
                <div className="mc-muted mc-ellipsis">{[d.artist, d.album].filter(Boolean).join(" · ")}</div>
                <div className="mc-device-seek">
                  <span className="mc-muted">{fmtTime(pos)}</span>
                  <progress max={d.durationMs || 1} value={pos} />
                  <span className="mc-muted">{fmtTime(d.durationMs)}</span>
                </div>
              </>
            )}
            <div className="mc-device-actions">
              <button className="mc-icon-btn" aria-label={t("previous")} title={t("previous")} disabled={!has} onClick={() => send(d, "previous")}>
                <Icon name="prev" size={20} />
              </button>
              <button
                className="mc-icon-btn mc-device-play"
                aria-label={t(d.status === "playing" ? "pause" : "play")}
                title={t(d.status === "playing" ? "pause" : "play")}
                disabled={!has}
                onClick={() => send(d, d.status === "playing" ? "pause" : "play")}
              >
                <Icon name={d.status === "playing" ? "pause" : "play"} size={22} />
              </button>
              <button className="mc-icon-btn" aria-label={t("next")} title={t("next")} disabled={!has} onClick={() => send(d, "next")}>
                <Icon name="next" size={20} />
              </button>
              <span className="mc-spacer" />
              <button className="mc-btn" disabled={!has || d.localTrackId == null} title={d.localTrackId == null ? t("notHere") : undefined} onClick={() => playHere(d)}>
                <Icon name="download" size={16} /> {t("playHere")}
              </button>
            </div>
          </section>
        );
      })}
    </div>
  );
}
