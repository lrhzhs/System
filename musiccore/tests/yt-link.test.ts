import { describe, expect, it } from "vitest";
import { linkEmbedUrl } from "../src/ui/YouTubeDock";
import { parseYouTubeLink } from "../src/ui/yt";

const V = "dQw4w9WgXcQ";
const L = "PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG";

describe("parseYouTubeLink", () => {
  it("reads the common link forms", () => {
    expect(parseYouTubeLink(`https://youtu.be/${V}?si=abc`)).toEqual({ video: V, list: null, start: 0 });
    expect(parseYouTubeLink(`https://www.youtube.com/watch?v=${V}&list=${L}&index=3`)).toEqual({ video: V, list: L, start: 0 });
    expect(parseYouTubeLink(`https://m.youtube.com/watch?v=${V}&t=1m30s`)).toEqual({ video: V, list: null, start: 90 });
    expect(parseYouTubeLink(`https://youtu.be/${V}?t=42`)?.start).toBe(42);
    expect(parseYouTubeLink(`https://music.youtube.com/watch?v=${V}`)?.video).toBe(V);
    expect(parseYouTubeLink(`https://www.youtube.com/shorts/${V}`)?.video).toBe(V);
    expect(parseYouTubeLink(`youtube.com/playlist?list=${L}`)).toEqual({ video: null, list: L, start: 0 });
    expect(parseYouTubeLink(`  ${V} `)?.video).toBe(V);
  });
  it("refuses other links and odd ids", () => {
    expect(parseYouTubeLink("https://example.com/watch?v=" + V)).toBeNull();
    expect(parseYouTubeLink("https://youtube.com/watch?v=<script>")).toBeNull();
    expect(parseYouTubeLink("javascript:alert(1)")).toBeNull();
    expect(parseYouTubeLink("hello")).toBeNull();
    expect(parseYouTubeLink("https://www.youtube.com/@channel")).toBeNull();
  });
  it("builds embed URLs for videos and playlists", () => {
    expect(linkEmbedUrl({ video: V, list: null, start: 5 })).toMatch(new RegExp(`^https://www\\.youtube-nocookie\\.com/embed/${V}\\?.*&start=5`));
    expect(linkEmbedUrl({ video: null, list: L, start: 0 })).toContain(`/embed/videoseries?`);
    expect(linkEmbedUrl({ video: null, list: L, start: 0 })).toContain(`&list=${L}`);
  });
});
