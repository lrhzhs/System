import { createContext, useCallback, useContext } from "react";
import type { MusicCore } from "../api/client";
import { translate, type Lang, type TextKey } from "../i18n";
import { syncErrorText } from "./sync";

export interface Ctx {
  mc: MusicCore;
  lang: Lang;
  toast: (message: string) => void;
  /** Bumped after scans and edits so lists reload. */
  libraryVersion: number;
  bumpLibrary: () => void;
}

export const MusicCtx = createContext<Ctx | null>(null);

export function useMc(): Ctx {
  const c = useContext(MusicCtx);
  if (!c) throw new Error("MusicCore UI used outside <MusicPanel>");
  return c;
}

export function useT() {
  const { lang } = useMc();
  return useCallback((key: TextKey, vars?: Record<string, string | number>) => translate(lang, key, vars), [lang]);
}

/** Runs an async action and shows failures as a toast (known error codes in words). */
export function useAction() {
  const { toast, lang } = useMc();
  return useCallback(
    (p: Promise<unknown>) => {
      p.catch((e) => {
        const raw = String(e);
        const text = syncErrorText((k, v) => translate(lang, k, v), raw);
        toast(text ?? raw);
      });
    },
    [toast, lang],
  );
}
