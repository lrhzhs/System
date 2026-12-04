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
