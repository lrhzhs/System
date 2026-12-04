/**
 * MusicCore module: public entry point for host apps (FocusForest).
 *
 *   import { MusicPanel, getMusicCore, isCompatible } from "musiccore";
 *   import "musiccore/styles.css";
 */
export * from "./api/types";
export { MusicCore, MUSICCORE_API_VERSION, coverUrl, currentPosition, getMusicCore, isCompatible } from "./api/client";
export { createFocusBridge, useFocusSession, type FocusBridge, type FocusTimer } from "./api/focus";
export { MusicPanel, type MusicPanelProps } from "./ui/MusicPanel";
export { YouTubeDock, youtubeEmbedUrl, type YouTubeDockProps } from "./ui/YouTubeDock";
export { setLanguage, getLanguage, type Lang } from "./i18n";
