import { useCallback, useEffect, useMemo, useState } from "react";
import type { AlbumRow, ArtistRow, SortKey, Track, TrackQuery } from "../api/types";
import { Cover } from "./Cover";
import { useAction, useMc, useT } from "./context";
import { useDebounced, usePaged } from "./hooks";
import { GetMusic } from "./GetMusic";
import { Icon } from "./icons";
import { TrackRow } from "./TrackRow";
import { VirtualGrid, VirtualList } from "./VirtualList";

export type LibraryMode = "songs" | "albums" | "artists";

interface Filter {
  album?: string;
  albumArtist?: string;
  artist?: string;
  title?: string;
}

const ROW = 52;

export function LibraryView({ mode, currentTrackId }: { mode: LibraryMode; currentTrackId: number | null }) {
  const t = useT();
  const [search, setSearch] = useState("");
  const [q, setQ] = useState("");
  const debounced = useDebounced(setQ, 200);
  const [filter, setFilter] = useState<Filter | null>(null);

  useEffect(() => setFilter(null), [mode]);

  const searchBox = (
    <input
      className="mc-search"
      type="search"
      placeholder={t("search")}
      value={search}
      onChange={(e) => {
        setSearch(e.target.value);
        debounced(e.target.value);
      }}
    />
  );

  if (filter || mode === "songs") {
    return (
      <SongsView
        search={q}
        searchBox={searchBox}
        filter={filter}
        onBack={filter ? () => setFilter(null) : undefined}
        currentTrackId={currentTrackId}
      />
    );
  }
  if (mode === "albums") return <AlbumsView search={q} searchBox={searchBox} onOpen={setFilter} />;
  return <ArtistsView search={q} searchBox={searchBox} onOpen={setFilter} />;
}

function SongsView({
  search,
  searchBox,
  filter,
  onBack,
  currentTrackId,
}: {
  search: string;
  searchBox: React.ReactNode;
  filter: Filter | null;
  onBack?: () => void;
  currentTrackId: number | null;
}) {
  const t = useT();
  const { mc, libraryVersion } = useMc();
  const run = useAction();
  const [sort, setSort] = useState<SortKey>("artist");
  const [favs, setFavs] = useState(false);

  const query: TrackQuery = useMemo(
    () => ({ search, sort, favoritesOnly: favs, artist: filter?.artist ?? null, album: filter?.album ?? null, albumArtist: filter?.albumArtist ?? null }),
    [search, sort, favs, filter],
  );
  const key = JSON.stringify(query) + "#" + libraryVersion;
  const fetch = useCallback((offset: number, limit: number) => mc.queryTracks({ ...query, offset, limit }), [mc, query]);
  const list = usePaged<Track>(fetch, key);

  return (
    <div className="mc-view">
      <div className="mc-toolbar">
        {onBack && (
          <button className="mc-icon-btn" onClick={onBack} aria-label={t("back")} title={t("back")}>
            <Icon name="back" />
          </button>
        )}
        {filter ? <div className="mc-toolbar-title">{filter.title}</div> : searchBox}
        <span className="mc-muted">{list.total != null ? t("tracksCount", { n: list.total }) : ""}</span>
        <div className="mc-spacer" />
        {!filter && (
          <>
            <button className={"mc-chip" + (favs ? " on" : "")} onClick={() => setFavs((f) => !f)}>
              <Icon name={favs ? "heart" : "heartOutline"} size={14} /> {t("favorites")}
            </button>
            <select className="mc-select" value={sort} onChange={(e) => setSort(e.target.value as SortKey)} aria-label={t("sortBy")}>
              <option value="artist">{t("sortArtist")}</option>
              <option value="title">{t("sortTitle")}</option>
              <option value="album">{t("sortAlbum")}</option>
              <option value="added">{t("sortAdded")}</option>
              <option value="duration">{t("sortDuration")}</option>
              <option value="playCount">{t("sortPlayCount")}</option>
            </select>
          </>
        )}
        <button className="mc-btn mc-primary" disabled={!list.total} onClick={() => run(mc.playQuery(query, { startIndex: 0, shuffle: false }))}>
          <Icon name="play" size={16} /> {t("playAll")}
        </button>
        <button className="mc-btn" disabled={!list.total} onClick={() => run(mc.playQuery(query, { startIndex: 0, shuffle: true }))}>
          <Icon name="shuffle" size={16} /> {t("shuffleAll")}
        </button>
      </div>
      {list.total === 0 ? (
        search || favs || filter ? <p className="mc-empty">—</p> : <GetMusic />
      ) : (
        <VirtualList
          count={list.total ?? 0}
          rowHeight={ROW}
          onRange={list.ensure}
          renderRow={(i) => {
            const tr = list.get(i);
            return (
              <TrackRow
                track={tr}
                active={tr?.id === currentTrackId}
                onPlay={() => run(mc.playQuery(query, { startIndex: i }))}
                onFavorite={(u) => list.patch(i, u)}
              />
            );
          }}
        />
      )}
    </div>
  );
}

function AlbumsView({ search, searchBox, onOpen }: { search: string; searchBox: React.ReactNode; onOpen: (f: Filter) => void }) {
  const t = useT();
  const { mc, libraryVersion, toast } = useMc();
  const [albums, setAlbums] = useState<AlbumRow[] | null>(null);
  useEffect(() => {
    mc.listAlbums(search).then(setAlbums, (e) => toast(String(e)));
  }, [mc, search, libraryVersion, toast]);
  return (
    <div className="mc-view">
      <div className="mc-toolbar">
        {searchBox}
        <span className="mc-muted">{albums ? t("albumsCount", { n: albums.length }) : ""}</span>
      </div>
      {albums?.length === 0 && (search ? <p className="mc-empty">—</p> : <GetMusic />)}
      <VirtualGrid
        count={albums?.length ?? 0}
        minWidth={140}
        renderItem={(i) => {
          const a = albums![i];
          return (
            <button
              key={a.albumArtist + "\u0001" + a.album}
              className="mc-card"
              onClick={() => onOpen({ album: a.album, albumArtist: a.albumArtist, title: `${a.album} — ${a.albumArtist || t("unknownArtist")}` })}
            >
              <Cover trackId={a.coverTrackId} size={132} />
              <span className="mc-card-title">{a.album}</span>
              <span className="mc-card-sub">
                {a.albumArtist || t("unknownArtist")}
                {a.year ? ` · ${a.year}` : ""}
              </span>
            </button>
          );
        }}
      />
    </div>
  );
}

function ArtistsView({ search, searchBox, onOpen }: { search: string; searchBox: React.ReactNode; onOpen: (f: Filter) => void }) {
  const t = useT();
  const { mc, libraryVersion, toast } = useMc();
  const [artists, setArtists] = useState<ArtistRow[] | null>(null);
  useEffect(() => {
    mc.listArtists(search).then(setArtists, (e) => toast(String(e)));
  }, [mc, search, libraryVersion, toast]);
  const list = artists ?? [];
  return (
    <div className="mc-view">
      <div className="mc-toolbar">{searchBox}</div>
      {artists?.length === 0 && (search ? <p className="mc-empty">—</p> : <GetMusic />)}
      <VirtualList
        count={list.length}
        rowHeight={ROW}
        renderRow={(i) => {
          const a = list[i];
          const name = a.artist || t("unknownArtist");
          return (
            <button className="mc-row mc-row-btn" onClick={() => onOpen({ artist: a.artist, title: name })}>
              <div className="mc-avatar">{name.slice(0, 1).toUpperCase()}</div>
              <div className="mc-row-main">
                <div className="mc-row-title">{name}</div>
                <div className="mc-row-sub">
                  {t("tracksCount", { n: a.tracks })} · {t("albumsCount", { n: a.albums })}
                </div>
              </div>
            </button>
          );
        }}
      />
    </div>
  );
}
