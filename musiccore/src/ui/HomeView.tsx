import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type CSSProperties,
  type ReactNode,
} from "react";
import { coverUrl } from "../api/client";
import type { DayStat, Home, ListenStats, Mix, Track } from "../api/types";
import { locale, type Lang, type TextKey } from "../i18n";
import { Cover } from "./Cover";
import { useAction, useMc, useT } from "./context";
import { GetMusic } from "./GetMusic";
import { Icon } from "./icons";
import { useMenu } from "./Menu";

type T = ReturnType<typeof useT>;

function greeting(t: T, h = new Date().getHours()): string {
  return t(
    h >= 5 && h < 11
      ? "homeMorning"
      : h >= 11 && h < 17
        ? "homeDay"
        : h >= 17 && h < 22
          ? "homeEvening"
          : "homeNight",
  );
}

/** Card title for a mix. */
export function mixTitle(t: T, m: Mix, lang: Lang): string {
  switch (m.kind) {
    case "daily":
      return t("mixDaily");
    case "favorites":
      return t("mixFavorites");
    case "discover":
      return t("mixDiscover");
    case "artist":
      return t("mixArtist", { name: m.name });
    case "decade": {
      const y = Number(m.name);
      const short = y >= 1900 && y < 2000 ? String(y % 100) : String(y);
      return lang === "de" ? `${short}er` : `${short}s`;
    }
    default:
      return m.name;
  }
}

/** A stable colour per mix, so a card keeps its look from day to day. */
function mixHue(id: string): number {
  let h = 0;
  for (const c of id) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  return h % 360;
}

const fmtMinutes = (ms: number) => Math.round(ms / 60000);

/**
 * Start tab: a greeting, quick buttons, automatic mixes, recently played and added songs,
 * the most played ones, songs to rediscover, and this week's listening.
 */
export function HomeView({
  currentTrackId,
  onOpenLibrary,
}: {
  currentTrackId: number | null;
  onOpenLibrary: () => void;
}) {
  const t = useT();
  const { mc, toast, libraryVersion, lang } = useMc();
  const run = useAction();
  const [home, setHome] = useState<Home | null>(null);

  const load = useCallback(() => {
    mc.home().then(setHome, (e) => toast(String(e)));
  }, [mc, toast]);
  useEffect(load, [load, libraryVersion]);
  // A new song counts as played after a while: refresh "recently played" a bit later.
  const first = useRef(true);
  useEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    const id = window.setTimeout(load, 1500);
    return () => window.clearTimeout(id);
  }, [currentTrackId, load]);

  if (!home)
    return <div className="mc-view mc-scroll mc-home" aria-busy="true" />;
  if (home.totalTracks === 0) {
    return (
      <div className="mc-view mc-scroll mc-home">
        <header className="mc-home-hero">
          <h1>{greeting(t)}</h1>
        </header>
        <GetMusic />
      </div>
    );
  }

  const daily = home.mixes.find((m) => m.kind === "daily");
  const playMix = (m: Mix) =>
    run(
      mc.playMix(m.id).then((n) => {
        if (!n) toast(t("mixEmpty"));
      }),
    );

  return (
    <div className="mc-view mc-scroll mc-home">
      <header className="mc-home-hero">
        <h1>{greeting(t)}</h1>
        <p className="mc-muted">
          {t("homeLibrary", {
            n: home.totalTracks.toLocaleString(locale(lang)),
          })}
        </p>
        <div className="mc-home-quick">
          <button
            className="mc-btn mc-primary"
            onClick={() => run(mc.playQuery({}, { shuffle: true }))}
          >
            <Icon name="shuffle" size={18} /> {t("shuffleAll")}
          </button>
          {daily && (
            <button className="mc-btn" onClick={() => playMix(daily)}>
              <Icon name="play" size={18} /> {t("mixDaily")}
            </button>
          )}
          <button className="mc-btn" onClick={onOpenLibrary}>
            <Icon name="library" size={18} /> {t("library")}
          </button>
        </div>
      </header>

      {home.mixes.length > 0 && (
        <Shelf title={t("homeMixes")} hint={t("homeMixesHint")}>
          {home.mixes.map((m) => (
            <MixCard key={m.id} mix={m} onPlay={() => playMix(m)} />
          ))}
        </Shelf>
      )}
      <TrackShelf
        title={t("homeRecent")}
        tracks={home.recent}
        currentTrackId={currentTrackId}
      />
      <StatsCard stats={home.stats} />
      <TrackShelf
        title={t("homeAdded")}
        tracks={home.added}
        currentTrackId={currentTrackId}
      />
      <TrackShelf
        title={t("homeTop")}
        tracks={home.top}
        currentTrackId={currentTrackId}
        showPlays
      />
      <TrackShelf
        title={t("homeRediscover")}
        hint={t("homeRediscoverHint")}
        tracks={home.rediscover}
        currentTrackId={currentTrackId}
      />
    </div>
  );
}

/** A titled, sideways-scrolling row. */
function Shelf({
  title,
  hint,
  children,
}: {
  title: string;
  hint?: string;
  children: ReactNode;
}) {
  return (
    <section className="mc-home-shelf">
      <h2>{title}</h2>
      {hint && <p className="mc-home-hint">{hint}</p>}
      <div className="mc-home-rail">{children}</div>
    </section>
  );
}

function MixCard({ mix, onPlay }: { mix: Mix; onPlay: () => void }) {
  const t = useT();
  const { lang } = useMc();
  const title = mixTitle(t, mix, lang);
  const hue = mixHue(mix.id);
  const ids =
    mix.coverIds.length >= 4
      ? mix.coverIds.slice(0, 4)
      : mix.coverIds.slice(0, 1);
  return (
    <button
      className="mc-home-mix"
      onClick={onPlay}
      title={t("playMix", { name: title })}
      style={{ "--mix-hue": hue } as CSSProperties}
    >
      <span className={"mc-home-mix-art" + (ids.length === 4 ? " grid" : "")}>
        {ids.map((id) => (
          <CoverImg key={id} id={id} />
        ))}
        <span className="mc-home-mix-shade" />
        <span className="mc-home-mix-name">{title}</span>
        <span className="mc-home-play" aria-hidden="true">
          <Icon name="play" size={22} />
        </span>
      </span>
      <span className="mc-home-sub">{t("mixSongs", { n: mix.tracks })}</span>
    </button>
  );
}

/** A cover filling its box, or nothing (the card's colour shows) if the song has none. */
function CoverImg({ id }: { id: number }) {
  const [ok, setOk] = useState(true);
  return ok ? (
    <img
      src={coverUrl(id)}
      alt=""
      loading="lazy"
      decoding="async"
      draggable={false}
      onError={() => setOk(false)}
    />
  ) : (
    <span />
  );
}

function TrackShelf({
  title,
  hint,
  tracks,
  currentTrackId,
  showPlays,
}: {
  title: string;
  hint?: string;
  tracks: Track[];
  currentTrackId: number | null;
  showPlays?: boolean;
}) {
  const t = useT();
  const { mc } = useMc();
  const run = useAction();
  const openMenu = useMenu();
  if (!tracks.length) return null;
  const ids = tracks.map((x) => x.id);
  return (
    <Shelf title={title} hint={hint}>
      {tracks.map((tr, i) => (
        <div
          key={tr.id}
          className={
            "mc-home-song" + (tr.id === currentTrackId ? " current" : "")
          }
        >
          <button
            className="mc-home-song-main"
            title={`${tr.title} – ${tr.artist || t("unknownArtist")}`}
            onClick={() => run(mc.playTracks(ids, { startIndex: i }))}
            onContextMenu={(e) => {
              e.preventDefault();
              openMenu(tr, e.currentTarget);
            }}
          >
            <span className="mc-home-song-art">
              <Cover track={tr} size={140} />
              <span className="mc-home-play" aria-hidden="true">
                <Icon
                  name={tr.id === currentTrackId ? "volume" : "play"}
                  size={20}
                />
              </span>
            </span>
            <span className="mc-home-song-title">{tr.title}</span>
            <span className="mc-home-sub">
              {showPlays
                ? t("playedTimes", { n: tr.playCount })
                : tr.artist || t("unknownArtist")}
            </span>
          </button>
          <button
            className="mc-icon-btn mc-home-song-more"
            aria-label={t("more")}
            title={t("more")}
            onClick={(e) => openMenu(tr, e.currentTarget)}
          >
            <Icon name="more" size={18} />
          </button>
        </div>
      ))}
    </Shelf>
  );
}

const WEEKDAY_KEYS: TextKey[] = [
  "daySun",
  "dayMon",
  "dayTue",
  "dayWed",
  "dayThu",
  "dayFri",
  "daySat",
];

/** "Your week": listening time, a bar per day, the streak and top artists. */
function StatsCard({ stats }: { stats: ListenStats }) {
  const t = useT();
  const { lang } = useMc();
  const [hover, setHover] = useState<number | null>(null);
  if (stats.weekPlays === 0 && stats.totalPlays === 0) return null;
  const max = Math.max(1, ...stats.days.map((d) => d.ms));
  const minutes = fmtMinutes(stats.weekMs);
  const prev = fmtMinutes(stats.prevWeekMs);
  const change = prev > 0 ? Math.round(((minutes - prev) / prev) * 100) : null;
  const dayLabel = (d: DayStat) => t(WEEKDAY_KEYS[new Date(d.start).getDay()]);
  const dayLong = (d: DayStat) =>
    new Date(d.start).toLocaleDateString(locale(lang), {
      weekday: "short",
      day: "numeric",
      month: "short",
    });
  const shown = hover ?? stats.days.length - 1;
  const sd = stats.days[shown];
  return (
    <section className="mc-home-shelf">
      <h2>{t("homeWeek")}</h2>
      <div className="mc-home-stats">
        <div className="mc-home-stats-head">
          <div>
            <div className="mc-home-big">
              {minutes.toLocaleString(locale(lang))}{" "}
              <span>{t("minutesShort")}</span>
            </div>
            <div className="mc-muted">
              {t("homeWeekPlays", { n: stats.weekPlays })}
              {change !== null &&
                ` · ${change >= 0 ? "+" : "−"}${Math.abs(change)} % ${t("homeVsLastWeek")}`}
            </div>
          </div>
          {stats.streakDays > 1 && (
            <div className="mc-home-streak" title={t("homeStreakHint")}>
              <b>{stats.streakDays}</b>
              <span>{t("homeStreak")}</span>
            </div>
          )}
        </div>
        <div
          className="mc-home-bars"
          role="img"
          aria-label={stats.days
            .map(
              (d) => `${dayLong(d)}: ${fmtMinutes(d.ms)} ${t("minutesShort")}`,
            )
            .join(", ")}
          onMouseLeave={() => setHover(null)}
        >
          {stats.days.map((d, i) => (
            <div
              key={d.start}
              className={"mc-home-bar" + (i === shown ? " on" : "")}
              onMouseEnter={() => setHover(i)}
              onClick={() => setHover(i)}
            >
              <span className="mc-home-bar-track">
                <span
                  className="mc-home-bar-fill"
                  style={{
                    height: d.ms ? `max(4px, ${(d.ms / max) * 100}%)` : 0,
                  }}
                />
              </span>
              <span className="mc-home-bar-day">{dayLabel(d)}</span>
            </div>
          ))}
        </div>
        <div className="mc-home-bar-readout" aria-live="polite">
          {sd && (
            <>
              <b>{dayLong(sd)}</b>: {fmtMinutes(sd.ms)} {t("minutesShort")} ·{" "}
              {t("homeWeekPlays", { n: sd.plays })}
            </>
          )}
        </div>
        {stats.topArtists.length > 0 && (
          <div className="mc-home-artists">
            <h3>{t("homeTopArtists")}</h3>
            <ol>
              {stats.topArtists.map((a) => (
                <li key={a.artist}>
                  <Cover trackId={a.coverId} size={36} />
                  <span className="mc-ellipsis">{a.artist}</span>
                  <span className="mc-muted">
                    {t("playedTimes", { n: a.plays })}
                  </span>
                </li>
              ))}
            </ol>
          </div>
        )}
        {stats.weekPlays === 0 && (
          <p className="mc-muted">{t("homeWeekEmpty")}</p>
        )}
      </div>
    </section>
  );
}
