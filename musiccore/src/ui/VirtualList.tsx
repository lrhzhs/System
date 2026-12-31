import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from "react";

/**
 * Fixed-row-height virtual list: only the rows on screen (+ a few) exist in the DOM,
 * so a library of 20 000 songs costs the same as one of 50.
 */
export function VirtualList({
  count,
  rowHeight,
  renderRow,
  onRange,
  overscan = 6,
  scrollToIndex,
}: {
  count: number;
  rowHeight: number;
  renderRow: (index: number) => ReactNode;
  onRange?: (first: number, last: number) => void;
  overscan?: number;
  scrollToIndex?: number | null;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const [scrollTop, setScrollTop] = useState(0);
  const [height, setHeight] = useState(400);

  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    setHeight(el.clientHeight);
    const ro = new ResizeObserver(() => setHeight(el.clientHeight));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  // Only when the index itself changes (a new song), not when the list is redrawn.
  useEffect(() => {
    const el = ref.current;
    if (el && scrollToIndex != null && scrollToIndex >= 0) {
      const top = scrollToIndex * rowHeight;
      if (top < el.scrollTop || top > el.scrollTop + el.clientHeight - rowHeight) el.scrollTop = Math.max(0, top - el.clientHeight / 3);
    }
  }, [scrollToIndex, rowHeight]);

  const first = Math.max(0, Math.floor(scrollTop / rowHeight) - overscan);
  const last = Math.min(count - 1, Math.ceil((scrollTop + height) / rowHeight) + overscan);

  useEffect(() => {
    if (count > 0) onRange?.(first, last);
  }, [first, last, count, onRange]);

  const rows: ReactNode[] = [];
  for (let i = first; i <= last; i++) {
    rows.push(
      <div key={i} className="mc-vrow" style={{ top: i * rowHeight, height: rowHeight }}>
        {renderRow(i)}
      </div>,
    );
  }
  return (
    <div ref={ref} className="mc-vlist" onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)}>
      <div style={{ height: count * rowHeight, position: "relative" }}>{rows}</div>
    </div>
  );
}

/**
 * Virtual grid of cards (albums): cards of at least `minWidth` px fill the width; only the rows on screen
 * exist in the DOM. The row height is measured from the first row.
 */
export function VirtualGrid({
  count,
  minWidth,
  gap = 14,
  padding = 12,
  renderItem,
}: {
  count: number;
  minWidth: number;
  gap?: number;
  padding?: number;
  renderItem: (index: number) => ReactNode;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const firstRow = useRef<HTMLDivElement>(null);
  const [box, setBox] = useState({ w: 800, h: 400 });
  const [scrollTop, setScrollTop] = useState(0);
  const [rowH, setRowH] = useState(minWidth + 60);

  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const read = () => setBox({ w: el.clientWidth, h: el.clientHeight });
    read();
    const ro = new ResizeObserver(read);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const cols = Math.max(1, Math.floor((box.w - 2 * padding + gap) / (minWidth + gap)));
  const rowCount = Math.ceil(count / cols);
  useLayoutEffect(() => {
    const h = firstRow.current?.offsetHeight;
    if (h && Math.abs(h + gap - rowH) > 0.5) setRowH(h + gap);
  });

  const first = Math.max(0, Math.floor(scrollTop / rowH) - 2);
  const last = Math.min(rowCount - 1, Math.ceil((scrollTop + box.h) / rowH) + 2);
  const rows: ReactNode[] = [];
  for (let r = first; r <= last; r++) {
    const items: ReactNode[] = [];
    for (let i = r * cols; i < Math.min(count, (r + 1) * cols); i++) items.push(renderItem(i));
    rows.push(
      <div
        key={r}
        ref={r === first ? firstRow : undefined}
        className="mc-vgrid-row"
        style={{ top: padding / 3 + r * rowH, left: padding, right: padding, gap, gridTemplateColumns: `repeat(${cols}, minmax(0, 1fr))` }}
      >
        {items}
      </div>,
    );
  }
  return (
    <div ref={ref} className="mc-vlist" onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)}>
      <div style={{ height: rowCount * rowH + padding, position: "relative" }}>{rows}</div>
    </div>
  );
}
