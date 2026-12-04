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
  note: <path d="M12 3v10.6A4 4 0 1014 17V7h4V3z" />,
  folder: <path d="M10 4l2 2h8a2 2 0 012 2v10a2 2 0 01-2 2H4a2 2 0 01-2-2V6a2 2 0 012-2z" />,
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
