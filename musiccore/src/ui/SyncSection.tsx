import { useCallback, useEffect, useState } from "react";
import type { SyncDevice, SyncLogEntry, SyncStatus, SyncTransfer } from "../api/types";
import { locale } from "../i18n";
import { useMc, useT } from "./context";
import { Icon } from "./icons";
import { fmtBytes, logText, syncErrorText } from "./sync";

/** Settings → Sync (Nextcloud): account, this device, file upload, other devices, the log. */
export function SyncSection() {
  const t = useT();
  const { mc, lang, toast } = useMc();
  const [s, setS] = useState<SyncStatus | null>(null);
  const [devices, setDevices] = useState<SyncDevice[]>([]);
  const [log, setLog] = useState<SyncLogEntry[]>([]);
  const [transfer, setTransfer] = useState<SyncTransfer | null>(null);
  const [form, setForm] = useState({ server: "", user: "", password: "" });
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [name, setName] = useState("");
  const [confirm, setConfirm] = useState<"" | "disconnect" | "removeUploads">("");
  const [showLog, setShowLog] = useState(false);

  const errText = useCallback((e: unknown) => syncErrorText(t, String(e)) ?? String(e), [t]);
  const load = useCallback(() => {
    mc.syncStatus().then((st) => {
      setS(st);
      setName(st.deviceName);
      setTransfer(st.transfer);
      if (st.configured) {
        mc.syncDevices().then(setDevices, () => {});
        mc.syncLog(50).then(setLog, () => {});
      }
    }, () => {});
  }, [mc]);
  useEffect(() => {
    load();
    const a = mc.on("sync", (st) => {
      setS(st);
      setTransfer(st.transfer);
      if (!st.running) {
        mc.syncDevices().then(setDevices, () => {});
        mc.syncLog(50).then(setLog, () => {});
      }
    });
    const b = mc.on("syncTransfer", setTransfer);
    return () => {
      a();
      b();
    };
  }, [mc, load]);

  const act = (p: Promise<SyncStatus | void>) => {
    setBusy(true);
    p.then((st) => st && setS(st))
      .catch((e) => toast(errText(e)))
      .finally(() => (setBusy(false), setConfirm(""), load()));
  };
  const when = (ms: number) => new Date(ms).toLocaleString(locale(lang), { dateStyle: "short", timeStyle: "short" });

  if (!s) return null;
  return (
    <section className="mc-sync">
      <h3>
        <Icon name="sync" size={16} /> {t("syncTitle")}
      </h3>
      <p className="mc-muted">{t("syncIntro")}</p>
      <p className="mc-muted">{t("syncWhat")}</p>

      {!s.configured ? (
        <form
          className="mc-sync-form"
          onSubmit={(e) => {
            e.preventDefault();
            setBusy(true);
            setFormError(null);
            mc.syncSetAccount(form.server.trim(), form.user.trim(), form.password)
              .then((st) => (setS(st), setForm({ server: "", user: "", password: "" }), load()))
              .catch((err) => setFormError(errText(err)))
              .finally(() => setBusy(false));
          }}
        >
          <p className="mc-muted">{t("syncHostHint")}</p>
          <label className="mc-field">
            <span>{t("syncServer")}</span>
            <input
              value={form.server}
              placeholder="https://cloud.example.com"
              inputMode="url"
              autoComplete="url"
              spellCheck={false}
              onChange={(e) => setForm({ ...form, server: e.target.value })}
            />
          </label>
          <label className="mc-field">
            <span>{t("syncUser")}</span>
            <input value={form.user} autoComplete="username" spellCheck={false} onChange={(e) => setForm({ ...form, user: e.target.value })} />
          </label>
          <label className="mc-field">
            <span>{t("syncAppPassword")}</span>
            <input
              type="password"
              value={form.password}
              autoComplete="current-password"
              onChange={(e) => setForm({ ...form, password: e.target.value })}
            />
            <span className="mc-muted mc-block">{t("syncAppPasswordHint")}</span>
          </label>
          {formError && (
            <p className="mc-sync-error" role="alert">
              {formError}
            </p>
          )}
          <button className="mc-btn mc-primary" type="submit" disabled={busy || !form.server.trim() || !form.user.trim() || !form.password}>
            {busy ? t("syncRunning") : t("syncConnect")}
          </button>
        </form>
      ) : (
        <>
          <p>{t("syncConnectedAs", { user: s.user, server: s.server.replace(/^https?:\/\//, "") })}</p>
          <div className="mc-row-inline">
            <button className="mc-btn mc-primary" disabled={s.running || busy} onClick={() => act(mc.syncNow())}>
              <Icon name="sync" size={16} /> {s.running ? t("syncRunning") : t("syncNow")}
            </button>
            <span className="mc-muted">{s.lastSync ? t("syncLast", { when: when(s.lastSync) }) : t("syncNever")}</span>
          </div>
          {s.lastError && (
            <p className="mc-sync-error" role="alert">
              {syncErrorText(t, s.lastError) ?? s.lastError}
            </p>
          )}
          <label className="mc-field">
            <span>{t("syncDeviceName")}</span>
            <input
              value={name}
              maxLength={40}
              onChange={(e) => setName(e.target.value)}
              onBlur={() => name.trim() !== s.deviceName && act(mc.syncSetOptions({ deviceName: name }))}
            />
          </label>
          <p className="mc-muted">{t(s.secureStorage ? "syncSecure" : "syncNotSecure")}</p>

          <label className="mc-check">
            <input type="checkbox" checked={s.copyAll} disabled={busy} onChange={(e) => act(mc.syncSetOptions({ copyAll: e.target.checked }))} />
            <span>
              <b>{t("syncCopyAll")}</b>
              <span className="mc-muted mc-block">{t("syncCopyAllHint")}</span>
            </span>
          </label>
          {s.copyAll && s.fromOtherDevices > 0 && <p className="mc-muted">{t("syncFromOthers", { n: s.fromOtherDevices })}</p>}
          {!s.copyAll && (
            <label className="mc-check">
              <input type="checkbox" checked={s.uploadFiles} disabled={busy} onChange={(e) => act(mc.syncSetOptions({ uploadFiles: e.target.checked }))} />
              <span>
                {t("syncUpload")}
                <span className="mc-muted mc-block">{t("syncUploadHint")}</span>
              </span>
            </label>
          )}
          {transfer && (
            <div className="mc-sync-transfer">
              <span className="mc-ellipsis">
                {t(transfer.kind === "upload" ? "syncUploading" : "syncDownloading", {
                  done: transfer.done,
                  total: transfer.total,
                  title: transfer.title,
                })}
              </span>
              <progress max={transfer.totalBytes || 1} value={transfer.bytes} />
              <span className="mc-muted">
                {fmtBytes(transfer.bytes)} / {fmtBytes(transfer.totalBytes)}
              </span>
              <button className="mc-btn" onClick={() => mc.syncCancelTransfer()}>
                {t("cancel")}
              </button>
            </div>
          )}

          <h4>{t("syncDevices")}</h4>
          {devices.length === 0 ? (
            <p className="mc-muted">{t("syncNoDevices")}</p>
          ) : (
            <ul className="mc-sync-devices">
              {devices.map((d) => (
                <li key={d.id}>
                  <Icon name={d.platform === "android" ? "phone" : "computer"} size={16} /> <b>{d.name}</b>{" "}
                  <span className="mc-muted">{t("syncDeviceLine", { n: d.tracks, when: when(d.updatedAt) })}</span>
                </li>
              ))}
            </ul>
          )}

          <h4>
            <button className="mc-link" aria-expanded={showLog} onClick={() => setShowLog(!showLog)}>
              {t("syncLog")} ({log.length})
            </button>
          </h4>
          {showLog &&
            (log.length === 0 ? (
              <p className="mc-muted">{t("syncLogEmpty")}</p>
            ) : (
              <ul className="mc-sync-log">
                {log.map((e) => (
                  <li key={e.id} className={"mc-sync-log-" + e.kind}>
                    <time className="mc-muted">{when(e.at)}</time> {logText(t, e)}
                  </li>
                ))}
              </ul>
            ))}

          <div className="mc-row-inline">
            <button
              className={"mc-btn" + (confirm === "removeUploads" ? " mc-danger" : "")}
              disabled={busy}
              onBlur={() => setConfirm("")}
              onClick={() => (confirm === "removeUploads" ? act(mc.syncRemoveUploads()) : setConfirm("removeUploads"))}
            >
              <Icon name="trash" size={16} /> {t("syncRemoveUploads")}
              {confirm === "removeUploads" ? "?" : ""}
            </button>
            <button
              className={"mc-btn" + (confirm === "disconnect" ? " mc-danger" : "")}
              disabled={busy}
              title={t("syncDisconnectHint")}
              onBlur={() => setConfirm("")}
              onClick={() => (confirm === "disconnect" ? act(mc.syncForgetAccount()) : setConfirm("disconnect"))}
            >
              {t("syncDisconnect")}
              {confirm === "disconnect" ? "?" : ""}
            </button>
          </div>
          <p className="mc-muted">{t("syncDisconnectHint")}</p>
        </>
      )}
    </section>
  );
}
