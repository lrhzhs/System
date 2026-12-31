import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// Standalone dev/test host only. FocusForest imports src/ directly.
export default defineConfig({
  plugins: [react()],
  clearScreen: false,
  server: { port: 1430, strictPort: true },
  build: { target: "es2020", outDir: "dist" },
});
