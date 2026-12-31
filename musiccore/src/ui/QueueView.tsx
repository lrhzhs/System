import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type PointerEvent as ReactPointerEvent,
} from "react";
import type { PlayerSnapshot, QueueEntry } from "../api/types";
import { useAction, useMc, useT } from "./context";
import { usePaged } from "./hooks";
import { Icon } from "./icons";
import { swipeStyle, useSwipe, useSwipeEnabled } from "./swipe";
import { TrackRow } from "./TrackRow";
import { VirtualList } from "./VirtualList";

const ROW = 52;
/** Pointer this close to the list's top or bottom edge scrolls it while dragging. */
const EDGE = 48;

interface Drag {
  from: number;
  to: number;
  /** How far the row has moved (px), scrolling included. */
  dy: number;
}

/** Where a row dragged `dy` px from `from` lands. */
export function dropIndex(from: number, dy: number, total: number): number {
  return Math.max(0, Math.min(total - 1, from + Math.round(dy / ROW)));
}

/**
 * The queue: tap to play, drag the grip to move a song, swipe a song to the left to take it
 * out. At the bottom: what happens when the queue runs out (autoplay).
 */
export function QueueView({ snap }: { snap: PlayerSnapshot | null }) {
  const t = useT();
  const { mc } = useMc();
  const run = useAction();
  const fetch = useCallback(
    (offset: number, limit: number) => mc.queuePage(offset, limit),
    [mc],
  );
  const list = usePaged<QueueEntry>(fetch, String(snap?.queueVersion ?? 0));
  const total = list.total ?? 0;
  const current = snap?.index ?? null;
  const [drag, setDrag] = useState<Drag | null>(null);
  const box = useRef<HTMLDivElement>(null);

  // Dragging: window listeners, so it goes on when the row scrolls out of the DOM.
  const startDrag = (from: number, e: ReactPointerEvent) => {
    e.preventDefault();
    const vlist = box.current?.querySelector<HTMLElement>(".mc-vlist");
    const startY = e.clientY;
    const startScroll = vlist?.scrollTop ?? 0;
    let lastY = startY;
    let scrollTimer = 0;
    const update = () => {
      const dy = lastY - startY + ((vlist?.scrollTop ?? 0) - startScroll);
      setDrag({ from, dy, to: dropIndex(from, dy, total) });
    };
    const edgeScroll = () => {
      if (!vlist) return;
      const r = vlist.getBoundingClientRect();
      const step =
        lastY < r.top + EDGE ? -12 : lastY > r.bottom - EDGE ? 12 : 0;
      if (step) {
        vlist.scrollTop += step;
        update();
      }
    };
    const move = (ev: PointerEvent) => {
      lastY = ev.clientY;
      update();
    };
    const end = (ev: PointerEvent) => {
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerup", end);
      window.removeEventListener("pointercancel", end);
      window.clearInterval(scrollTimer);
      const dy = ev.clientY - startY + ((vlist?.scrollTop ?? 0) - startScroll);
      const to = dropIndex(from, dy, total);
      setDrag(null);
      if (ev.type === "pointerup" && to !== from) run(mc.queueMove(from, to));
    };
    window.addEventListener("pointermove", move);
    window.addEventListener("pointerup", end);
    window.addEventListener("pointercancel", end);
    scrollTimer = window.setInterval(edgeScroll, 30);
    setDrag({ from, to: from, dy: 0 });
  };

  // Keep the drag in step when the list reloads under it (another device, autoplay).
  useEffect(() => setDrag(null), [snap?.queueVersion]);

  return (
    <div className="mc-view" ref={box}>
      <div className="mc-toolbar">
        <div className="mc-toolbar-title">{t("queue")}</div>
        <span className="mc-muted">{t("tracksCount", { n: total })}</span>
        <div className="mc-spacer" />
        <button
          className="mc-btn"
          disabled={!total}
          onClick={() => run(mc.queueClear())}
        >
          <Icon name="trash" size={16} /> {t("clearQueue")}
        </button>
      </div>
      {total === 0 ? (
        <p className="mc-empty">{t("emptyQueue")}</p>
      ) : (
        <>
          <p className="mc-queue-hint mc-muted">{t("queueHint")}</p>
          <VirtualList
            count={total}
            rowHeight={ROW}
            onRange={list.ensure}
            scrollToIndex={drag ? null : current}
            renderRow={(i) => (
              <QueueRow
                index={i}
                total={total}
                entry={list.get(i)}
                active={i === current}
                drag={drag}
                onDragStart={startDrag}
                onPlay={() => run(mc.queueJump(i))}
                onRemove={() => run(mc.queueRemove(i))}
                onMove={(to) => run(mc.queueMove(i, to))}
              />
            )}
          />
        </>
      )}
      <label className="mc-queue-foot">
        <Icon name="playlistAdd" size={18} />
        <span>
          <b>{t("autoplay")}</b>
          <span className="mc-muted">{t("autoplayHint")}</span>
        </span>
        <input
          type="checkbox"
          className="mc-toggle"
          checked={snap?.autoplay ?? true}
          onChange={(e) => run(mc.setAutoplay(e.target.checked))}
        />
      </label>
    </div>
  );
}

function QueueRow({
  index,
  total,
  entry,
  active,
  drag,
  onDragStart,
  onPlay,
  onRemove,
  onMove,
}: {
  index: number;
  total: number;
  entry: QueueEntry | undefined;
  active: boolean;
  drag: Drag | null;
  onDragStart: (from: number, e: ReactPointerEvent) => void;
  onPlay: () => void;
  onRemove: () => void;
  onMove: (to: number) => void;
}) {
  const t = useT();
  const ref = useRef<HTMLDivElement>(null);
  const swipe = useSwipe(ref, { left: onRemove }, useSwipeEnabled() && !drag);
  const dragging = drag?.from === index;
  const mark =
    drag && !dragging && drag.to === index
      ? drag.to < drag.from
        ? " drop-above"
        : " drop-below"
      : "";
  const swiping = swipe.x < 0 || (swipe.x !== 0 && !swipe.dragging);
  return (
    <div
      ref={ref}
      className={"mc-qrow" + (dragging ? " dragging" : "") + mark}
      style={dragging ? { transform: `translateY(${drag.dy}px)` } : undefined}
    >
      {swiping && (
        <span className="mc-qrow-remove" aria-hidden="true">
          <Icon name="trash" size={18} />
        </span>
      )}
      <div className="mc-qrow-front" style={swipeStyle({ ...swipe, y: 0 })}>
        <button
          className="mc-icon-btn mc-qrow-grip"
          aria-label={t("dragToMove")}
          title={t("dragToMove")}
          onPointerDown={(e) => e.button === 0 && onDragStart(index, e)}
          onKeyDown={(e) => {
            // Keyboard: ↑/↓ on the grip move the song.
            if (e.key === "ArrowUp" && index > 0)
              (e.preventDefault(), onMove(index - 1));
            if (e.key === "ArrowDown" && index < total - 1)
              (e.preventDefault(), onMove(index + 1));
          }}
        >
          <Icon name="grip" size={18} />
        </button>
        <TrackRow
          track={entry ? entry.track : undefined}
          active={active}
          onPlay={onPlay}
          actions={
            <button
              className="mc-icon-btn"
              aria-label={t("remove")}
              title={t("remove")}
              onClick={onRemove}
            >
              <Icon name="close" size={16} />
            </button>
          }
        />
      </div>
    </div>
  );
}
