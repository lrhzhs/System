/* Small inline icons (no icon font, nothing to download). 24×24, currentColor. */
import type { ReactElement } from "react";

const P: Record<string, ReactElement> = {
  play: <path d="M8 5.5v13l11-6.5z" />,
  pause: <path d="M7 5h4v14H7zM13 5h4v14h-4z" />,
  next: <path d="M6 6l8.5 6L6 18zM16 6h2v12h-2z" />,
  prev: <path d="M18 6l-8.5 6L18 18zM6 6h2v12H6z" />,
  shuffle: <path d="M16 4l4 4-4 4V9.5h-2.2l-6 8H4v-2h2.8l6-8H16zM4 6.5h3.8l2 2.7-1.2 1.6L6.8 8.5H4zm12 8V12l4 4-4 4v-3.5h-3.8l-2-2.7 1.2-1.6 1.8 2.3z" />,
  repeat: <path d="M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2z" />,
  repeatOne: <path d="M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2zM11 9.5h1.6V15H11v-3.6l-1 .5V10.4z" />,
  heart: <path d="M12 20.3l-1.4-1.3C5.4 14.4 2 11.3 2 7.6 2 4.6 4.4 2.3 7.4 2.3c1.7 0 3.3.8 4.6 2.1 1.3-1.3 2.9-2.1 4.6-2.1 3 0 5.4 2.3 5.4 5.3 0 3.7-3.4 6.8-8.6 11.4z" />,
  heartOutline: <path d="M16.6 2.3c-1.7 0-3.3.8-4.6 2.1-1.3-1.3-2.9-2.1-4.6-2.1C4.4 2.3 2 4.6 2 7.6c0 3.7 3.4 6.8 8.6 11.4l1.4 1.3 1.4-1.3c5.2-4.6 8.6-7.7 8.6-11.4 0-3-2.4-5.3-5.4-5.3zm-4.5 15.3l-.1.1-.1-.1C7.1 13.4 4 10.6 4 7.6c0-1.9 1.5-3.3 3.4-3.3 1.5 0 2.9.9 3.4 2.2h2.4c.5-1.3 1.9-2.2 3.4-2.2 1.9 0 3.4 1.4 3.4 3.3 0 3-3.1 5.8-7.9 10z" />,
  more: <path d="M12 8a2 2 0 110-4 2 2 0 010 4zm0 6a2 2 0 110-4 2 2 0 010 4zm0 6a2 2 0 110-4 2 2 0 010 4z" />,
  plus: <path d="M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6z" />,
  trash: <path d="M9 3h6l1 2h4v2H4V5h4zm-3 6h12l-1 12H7z" />,
  up: <path d="M12 6l6 6-1.4 1.4-3.6-3.6V19h-2V9.8l-3.6 3.6L6 12z" />,
  down: <path d="M12 18l-6-6 1.4-1.4 3.6 3.6V5h2v9.2l3.6-3.6L18 12z" />,
  moon: <path d="M12.3 3a7 7 0 108.7 8.7A8.5 8.5 0 0112.3 3z" />,
  volume: <path d="M4 9v6h4l5 4V5L8 9zm12.5 3a4.5 4.5 0 00-2.5-4v8a4.5 4.5 0 002.5-4zM14 3.2v2.1a7 7 0 010 13.4v2.1a9 9 0 000-17.6z" />,
  back: <path d="M15.4 7.4L14 6l-6 6 6 6 1.4-1.4L10.8 12z" />,
  chevronDown: <path d="M7.4 8.6L12 13.2l4.6-4.6L18 10l-6 6-6-6z" />,
  note: <path d="M12 3v10.6A4 4 0 1014 17V7h4V3z" />,
  folder: <path d="M10 4l2 2h8a2 2 0 012 2v10a2 2 0 01-2 2H4a2 2 0 01-2-2V6a2 2 0 012-2z" />,
  lyrics: <path d="M4 5h16v2H4zm0 4h10v2H4zm0 4h16v2H4zm0 4h10v2H4zm13-1.5a2.5 2.5 0 112.5 2.5V22h-1.5v-4.4A2.5 2.5 0 0117 15.5z" />,
  fullscreen: <path d="M4 4h6v2H6v4H4zm10 0h6v6h-2V6h-4zM4 14h2v4h4v2H4zm14 0h2v6h-6v-2h4z" />,
  fullscreenExit: <path d="M8 4h2v6H4V8h4zm6 0h2v4h4v2h-6zM4 14h6v6H8v-4H4zm10 0h6v2h-4v4h-2z" />,
  search: <path d="M10 3a7 7 0 015.6 11.2l5.1 5.1-1.4 1.4-5.1-5.1A7 7 0 1110 3zm0 2a5 5 0 100 10 5 5 0 000-10z" />,
  file: <path d="M6 2h8l6 6v14H6zm7 1.5V9h5.5zM9 13h8v2H9zm0 4h8v2H9z" />,
  fingerprint: <path d="M12 3a9 9 0 019 9h-2a7 7 0 00-14 0H3a9 9 0 019-9zm0 4a5 5 0 015 5c0 3-1 5.5-2.5 7.5l-1.6-1.2C14.2 16.6 15 14.5 15 12a3 3 0 00-6 0c0 2-.6 3.8-1.6 5.2l-1.6-1.2C6.6 14.9 7 13.5 7 12a5 5 0 015-5zm0 4a1 1 0 011 1c0 3.6-1.2 6.4-3.2 8.7l-1.5-1.3C10 17.4 11 15 11 12a1 1 0 011-1z" />,
  sync: <path d="M12 4a8 8 0 017.4 5H17v2h6V5h-2v2.3A10 10 0 002 12h2a8 8 0 018-8zm8 8a8 8 0 01-15.4 3H7v-2H1v6h2v-2.3A10 10 0 0022 12z" />,
  phone: <path d="M7 2h10a2 2 0 012 2v16a2 2 0 01-2 2H7a2 2 0 01-2-2V4a2 2 0 012-2zm0 3v13h10V5zm4 14.5v1h2v-1z" />,
  computer: <path d="M3 4h18a1 1 0 011 1v11a1 1 0 01-1 1h-7v2h3v2H7v-2h3v-2H3a1 1 0 01-1-1V5a1 1 0 011-1zm1 2v9h16V6z" />,
  download: <path d="M11 3h2v9.2l3.6-3.6L18 10l-6 6-6-6 1.4-1.4 3.6 3.6zM4 18h16v2H4z" />,
  library: <path d="M4 4h3v16H4zm5 0h3v16H9zm4.6 1.1l2.9-.8 4.1 15.4-2.9.8z" />,
  playlist: <path d="M3 5h13v2H3zm0 4h13v2H3zm0 4h9v2H3zm14-1v5.3a2.7 2.7 0 101.8 2.5V14H22v-2z" />,
  youtube: <path d="M4.5 5h15A2.5 2.5 0 0122 7.5v9a2.5 2.5 0 01-2.5 2.5h-15A2.5 2.5 0 012 16.5v-9A2.5 2.5 0 014.5 5zM10 9v6l5.2-3z" />,
  queue: <path d="M3 6h13v2H3zm0 4h13v2H3zm0 4h8v2H3zm11 0v6l6-3z" />,
  settings: <path d="M19.1 12.9a7 7 0 000-1.9l2-1.6a.5.5 0 00.1-.6l-1.9-3.3a.5.5 0 00-.6-.2l-2.4 1a7 7 0 00-1.6-.9l-.4-2.6a.5.5 0 00-.5-.4h-3.8a.5.5 0 00-.5.4l-.4 2.6a7 7 0 00-1.6.9l-2.4-1a.5.5 0 00-.6.2L2.7 8.8a.5.5 0 00.1.6l2 1.6a7 7 0 000 1.9l-2 1.6a.5.5 0 00-.1.6l1.9 3.3a.5.5 0 00.6.2l2.4-1a7 7 0 001.6.9l.4 2.6a.5.5 0 00.5.4h3.8a.5.5 0 00.5-.4l.4-2.6a7 7 0 001.6-.9l2.4 1a.5.5 0 00.6-.2l1.9-3.3a.5.5 0 00-.1-.6zM12 15.5a3.5 3.5 0 110-7 3.5 3.5 0 010 7z" />,
  devices: <path d="M3 4h15v2H5v9h7v2H3zm11 4h7a1 1 0 011 1v10a1 1 0 01-1 1h-7a1 1 0 01-1-1V9a1 1 0 011-1zm1 2v8h5v-8zM6 19h6v2H6z" />,
  tune: <path d="M5 3h2v6H5zM3 10h6v2H3zm2 3h2v8H5zm6-10h2v12h-2zm-2 13h6v2H9zm2 3h2v2h-2zm6-16h2v2h-2zm-2 3h6v2h-6zm2 3h2v12h-2z" />,
  playlistAdd: <path d="M3 5h13v2H3zm0 4h13v2H3zm0 4h9v2H3zm14 0v-3h2v3h3v2h-3v3h-2v-3h-3v-2z" />,
  swipe: <path d="M9 3a2 2 0 012 2v6.3l5.6 1.1a2 2 0 011.6 2.2l-.7 5.4A2 2 0 0115.5 22H10a2 2 0 01-1.6-.8l-4-5.3 1.5-1.4L8 16V5a2 2 0 011-2zM2 6l3-3v2h-.5v2H5v2zm20 0l-3 3V7h-1.5V5H19V3z" />,
  home: <path d="M12 3l9 8h-3v9h-5v-6h-2v6H6v-9H3z" />,
  back5: (
    <>
      <path d="M12 4V1L7 5l5 4V6a7 7 0 11-7 7H3a9 9 0 109-9z" />
      <text x="12" y="16.6" textAnchor="middle" fontSize="8" fontWeight="700" fontFamily="system-ui, sans-serif">
        5
      </text>
    </>
  ),
  fwd5: (
    <>
      <path d="M12 4V1l5 4-5 4V6a7 7 0 107 7h2a9 9 0 11-9-9z" />
      <text x="12" y="16.6" textAnchor="middle" fontSize="8" fontWeight="700" fontFamily="system-ui, sans-serif">
        5
      </text>
    </>
  ),
  grip: <path d="M8 5h2v2H8zm6 0h2v2h-2zM8 11h2v2H8zm6 0h2v2h-2zM8 17h2v2H8zm6 0h2v2h-2z" />,
  close: <path d="M18.3 5.7L12 12l6.3 6.3-1.4 1.4L10.6 13.4 4.3 19.7 2.9 18.3 9.2 12 2.9 5.7l1.4-1.4 6.3 6.3 6.3-6.3z" />,
};

export type IconName = keyof typeof P;

export function Icon({ name, size = 20 }: { name: IconName; size?: number }) {
  return (
    <svg className="mc-ico" width={size} height={size} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
      {P[name]}
    </svg>
  );
}
