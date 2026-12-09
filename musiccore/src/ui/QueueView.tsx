import { useCallback } from "react";
import type { PlayerSnapshot, QueueEntry } from "../api/types";
import { useAction, useMc, useT } from "./context";
import { usePaged } from "./hooks";
import { Icon } from "./icons";
import { TrackRow } from "./TrackRow";
import { VirtualList } from "./VirtualList";

export function QueueView({ snap }: { snap: PlayerSnapshot | null }) {
  const t = useT();
  const { mc } = useMc();
  const run = useAction();
  const fetch = useCallback((offset: number, limit: number) => mc.queuePage(offset, limit), [mc]);
  const list = usePaged<QueueEntry>(fetch, String(snap?.queueVersion ?? 0));
  const total = list.total ?? 0;
  const current = snap?.index ?? null;

  return (
    <div className="mc-view">
      <div className="mc-toolbar">
        <div className="mc-toolbar-title">{t("queue")}</div>
        <span className="mc-muted">{t("tracksCount", { n: total })}</span>
        <div className="mc-spacer" />
        <button className="mc-btn" disabled={!total} onClick={() => run(mc.queueClear())}>
          <Icon name="trash" size={16} /> {t("clearQueue")}
        </button>
      </div>
      {total === 0 ? (
        <p className="mc-empty">{t("emptyQueue")}</p>
      ) : (
        <VirtualList
          count={total}
          rowHeight={52}
          onRange={list.ensure}
          scrollToIndex={current}
          renderRow={(i) => {
            const e = list.get(i);
            return (
              <TrackRow
                track={e ? e.track : undefined}
                active={i === current}
                onPlay={() => run(mc.queueJump(i))}
                actions={
                  <>
                    <button className="mc-icon-btn" disabled={i === 0} aria-label={t("moveUp")} title={t("moveUp")} onClick={() => run(mc.queueMove(i, i - 1))}>
                      <Icon name="up" size={16} />
                    </button>
                    <button className="mc-icon-btn" disabled={i === total - 1} aria-label={t("moveDown")} title={t("moveDown")} onClick={() => run(mc.queueMove(i, i + 1))}>
                      <Icon name="down" size={16} />
                    </button>
                    <button className="mc-icon-btn" aria-label={t("remove")} title={t("remove")} onClick={() => run(mc.queueRemove(i))}>
                      <Icon name="close" size={16} />
                    </button>
                  </>
                }
              />
            );
          }}
        />
      )}
    </div>
  );
}
