import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { MusicPanel } from "../ui/MusicPanel";
import "../ui/styles.css";
import "./standalone.css";

// Standalone MusicCore window, used for development and testing outside FocusForest.
createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <MusicPanel />
  </StrictMode>,
);
