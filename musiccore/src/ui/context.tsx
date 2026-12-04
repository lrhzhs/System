import { createContext, useCallback, useContext } from "react";
import type { MusicCore } from "../api/client";
import { translate, type Lang, type TextKey } from "../i18n";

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

/** Runs an async action and shows failures as a toast. */
export function useAction() {
  const { toast } = useMc();
  return useCallback(
    (p: Promise<unknown>) => {
      p.catch((e) => toast(String(e)));
    },
    [toast],
  );
}
