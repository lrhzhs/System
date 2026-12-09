// Renders the logo animation to PNG frames (6 s loop).
// Usage, from the musiccore folder:
//   npx serve -l 8766 .               (any static file server on the musiccore folder)
//   node branding/frames.cjs logo 1080 30 /tmp/frames
//   ffmpeg -framerate 30 -i /tmp/frames/f%04d.png -c:v libx264 -pix_fmt yuv420p -crf 18 logo.mp4
// Modes: logo (with the name), icon (no name), adaptive (Android adaptive icon framing).
const { chromium } = require("playwright");
(async () => {
  const [mode = "logo", size = "1080", fps = "30", dir = "frames", base = "http://localhost:8766"] = process.argv.slice(2);
  require("fs").mkdirSync(dir, { recursive: true });
  const b = await chromium.launch({ args: ["--use-gl=angle", "--use-angle=swiftshader", "--enable-unsafe-swiftshader"] });
  const p = await b.newPage({ viewport: { width: +size, height: +size } });
  p.on("pageerror", (e) => console.error("page error:", e.message));
  await p.goto(`${base}/branding/logo.html?mode=${mode}&capture&t=0&dpr=1`);
  await p.waitForFunction(() => window.ready);
  const n = 6 * +fps;
  for (let i = 0; i < n; i++) {
    await p.evaluate((t) => window.renderAt(t), i / +fps);
    await p.screenshot({ path: `${dir}/f${String(i).padStart(4, "0")}.png` });
  }
  await b.close();
})();
