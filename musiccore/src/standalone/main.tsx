import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { getMusicCore } from "../api/client";
import { MusicPanel } from "../ui/MusicPanel";
import "../ui/styles.css";
import "./standalone.css";

// Android draws edge-to-edge: leave room for the status and navigation bars. The plugin also
// pushes changes (rotation, keyboard); this reads the value at start.
getMusicCore()
  .systemInsets()
  .then((i) => {
    if (!i || !(i.top || i.bottom || i.left || i.right)) return;
    const s = document.documentElement.style;
    for (const k of ["top", "right", "bottom", "left"] as const) s.setProperty(`--mc-safe-${k}`, `${i[k]}px`);
  })
  .catch(() => {});

// Standalone MusicCore window, used for development and testing outside FocusForest.
createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <MusicPanel />
  </StrictMode>,
);
