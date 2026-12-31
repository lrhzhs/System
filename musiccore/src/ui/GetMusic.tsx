import { useEffect, useState } from "react";
import { useMc, useT } from "./context";
import { Icon } from "./icons";

let platform: Promise<string> | null = null;

/** Ways to bring music into the library: find it on the phone, or choose a folder. */
export function useGetMusic() {
  const t = useT();
  const { mc, toast, bumpLibrary } = useMc();
  const [android, setAndroid] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    platform ??= mc.info().then(
      (i) => i.platform,
      () => "",
    );
    let live = true;
    platform.then((p) => live && setAndroid(p === "android"));
    return () => {
      live = false;
    };
  }, [mc]);

  const guard = async (f: () => Promise<void>) => {
    setBusy(true);
    try {
      await f();
    } catch (e) {
      const m = String(e);
      toast(m.includes("unsupportedFolder") ? t("unsupportedFolder") : m);
    } finally {
      setBusy(false);
    }
  };

  /** Android: permission, then every folder with music from the phone's media index. */
  const findPhone = () =>
    guard(async () => {
      const n = await mc.importPhoneMusic();
      if (n === null) toast(t("permissionNeeded"));
      else if (n > 0) toast(t("phoneMusicAdded", { n }));
      else {
        const dirs = await mc.androidAudioDirs();
        toast(dirs.length ? t("phoneMusicKnown") : t("phoneMusicNone"));
      }
      bumpLibrary();
    });

  /** The system folder picker (Android's own on phones). */
  const choose = () =>
    guard(async () => {
      if (android && !(await mc.requestAudioPermission())) {
        toast(t("permissionNeeded"));
        return;
      }
      const p = await mc.pickFolder();
      if (!p) return;
      await mc.addFolder(p);
      await mc.scan();
      bumpLibrary();
    });

  return { android, busy, findPhone, choose };
}

/** Shown where the library is empty. */
export function GetMusic() {
  const t = useT();
  const { android, busy, findPhone, choose } = useGetMusic();
  return (
    <div className="mc-getmusic">
      <Icon name="note" size={40} />
      <p>{t(android ? "emptyLibraryPhone" : "emptyLibraryDesk")}</p>
      {android && (
        <button className="mc-btn mc-primary" disabled={busy} onClick={findPhone}>
          <Icon name="search" size={16} /> {t("findPhoneMusic")}
        </button>
      )}
      <button className={"mc-btn" + (android ? "" : " mc-primary")} disabled={busy} onClick={choose}>
        <Icon name="folder" size={16} /> {t(android ? "chooseFolder" : "addFolder")}
      </button>
    </div>
  );
}
