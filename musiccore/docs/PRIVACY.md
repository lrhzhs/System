# Privacy policy: MusicCore (music player in FocusForest)

> **Draft.** Fill in the parts in [brackets], have it checked, and publish it at a public URL
> (Google's OAuth consent screen needs that URL). This draft describes what the code does; it is not legal advice.

*Last updated: [date]*

**Who is responsible:** [name of the person or company that publishes FocusForest], [postal address], [e-mail].

MusicCore is the music player inside FocusForest. It runs on your device. It has **no ads, no analytics and no
telemetry**, and the developer receives no data about you or your music.

## What stays on your device

- Your music library: file paths, tags (title, artist, album, …), cover thumbnails, play counts, favorites,
  playlists, lyrics you import or that were found for you, and settings.
- A listening log for the Start tab's weekly stats: when a song was played and its length. Kept 400 days on this
  device only; it is not synced.
- If you connect YouTube: the titles and IDs of your YouTube playlists and liked videos, video titles, channel
  names, lengths, thumbnail addresses, and which local file you linked to which video. Your YouTube channel name.

This data is stored in a local database in the app's data folder. Uninstalling the app deletes it. It leaves the
device only through the sync described below, and only to your own Nextcloud.

## When MusicCore connects to the internet

Only for the following, and only in the situations described:

| Service | When | What is sent |
| --- | --- | --- |
| **LRCLIB** (lrclib.net) | Looking up lyrics, if "Search lyrics online" is on (can be switched off in the settings) | Title, artist, album and length of the song |
| **AcoustID / MusicBrainz** | Only when you click "Identify song" | An audio fingerprint (a short code computed from the sound, not the audio itself) and the song's length |
| **Google / YouTube** | Only after you connect YouTube | See below |
| **Your own Nextcloud** | Only after you set up sync | See below |

Each of these services sees your IP address, as any website does. Their own privacy policies apply.

## YouTube

MusicCore uses the **YouTube API Services**. By connecting YouTube you agree to the
[YouTube Terms of Service](https://www.youtube.com/t/terms). Google's handling of your data is described in the
[Google Privacy Policy](https://policies.google.com/privacy).

- **Access**: MusicCore asks Google only for *read-only* access to your YouTube account
  (`youtube.readonly`). It reads your channel name, your playlists, your liked videos and the videos in them.
  It cannot change, post or delete anything.
- **Sign-in**: on Windows, you sign in on Google's page in your browser. The sign-in (a refresh token) is kept in
  the Windows Credential Manager, protected by your Windows account. On other desktop systems it is kept only in
  memory until the app closes. On Android, Google Play services handles the sign-in; MusicCore keeps no token.
- **Your own Google project**: the sign-in uses a Google Cloud project you create yourself. On Windows, its client ID
  and client secret (which Google does not treat as confidential for desktop apps) are kept in the local library.
- **Search**: when you search YouTube in the app, the search words are sent to Google.
- **Playback**: videos play in YouTube's own embedded player (privacy-enhanced mode, `youtube-nocookie.com`).
  YouTube receives what it needs to play the video, as on its own website. MusicCore does not download or record
  videos or their audio.
- **Storage limit**: YouTube data that has not been refreshed from YouTube for 30 days is deleted automatically.
- **Disconnect**: "Disconnect" in the YouTube tab revokes MusicCore's access at Google and deletes all YouTube data
  from your device. You can also remove access at any time in your Google account:
  [security.google.com/settings/security/permissions](https://security.google.com/settings/security/permissions).
  After that, MusicCore can no longer read your account; the YouTube data saved on your device is deleted after
  30 days at the latest, or right away with "Disconnect".

MusicCore's use of information received from Google APIs follows the
[Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy),
including the Limited Use requirements. The data is used only to show and play your playlists in the app. It is
not sold, not used for advertising, and not shared with anyone.

## Sync through your Nextcloud

If you set up sync (or FocusForest passes its Nextcloud account to MusicCore), MusicCore stores in **your own**
Nextcloud, in the folder `musiccore/`: your playlists, favorites, play counts, lyrics corrections and imported lyrics,
song details you accepted, equalizer and lyrics-search settings, the name you gave each device, and each device's list
of songs (title, artist, album, length, file size). Music files are uploaded there only if you turn on "Also upload
music files". The developer has no access to your Nextcloud and receives nothing.

The Nextcloud app password is kept in Windows Credential Manager, or on Android encrypted with a key held by the
Android Keystore; on other systems only in memory. "Disconnect" in the sync settings forgets it. To delete the synced
data, delete the folder `musiccore/` in your Nextcloud. YouTube data is not synced.

## Your rights

As the data stays on your device, you control it: you can delete it by disconnecting YouTube, removing music
folders, or uninstalling the app. For questions, contact [e-mail]. If you live in the EU, you have the rights
of the GDPR (access, deletion, complaint to a supervisory authority).

## Changes

Changes to this policy will be published at this address with a new date.

---

# Datenschutzerklärung: MusicCore (Musikplayer in FocusForest), Kurzfassung

*Entwurf. Die englische Fassung oben ist ausführlicher; Angaben in [Klammern] ergänzen.*

**Verantwortlich:** [Name], [Anschrift], [E-Mail].

- Keine Werbung, keine Statistiken an Dritte, keine Telemetrie. Deine Bibliothek, Playlists, Songtexte und
  Einstellungen liegen in einer lokalen Datenbank auf deinem Gerät (und, wenn du es einrichtest, in deiner eigenen
  Nextcloud). Die Hörstatistik auf „Start“ entsteht nur auf deinem Gerät (wann welcher Titel lief, 400 Tage, wird
  nicht synchronisiert).
- **Internet** nur für: die Songtext-Suche bei LRCLIB (Titel, Interpret, Album, Länge; abschaltbar), die
  Titelerkennung bei AcoustID (nur auf Klick; ein Audio-Fingerabdruck, nicht die Musik) und YouTube (nur wenn du
  es verbindest).
- **YouTube**: MusicCore nutzt die YouTube API Services; mit dem Verbinden stimmst du den
  [YouTube-Nutzungsbedingungen](https://www.youtube.com/t/terms) zu, es gilt die
  [Google-Datenschutzerklärung](https://policies.google.com/privacy). Nur Lesezugriff (`youtube.readonly`).
  Gespeichert werden Playlist- und Videotitel, Kanalnamen und Vorschaubild-Adressen, höchstens 30 Tage ohne
  Aktualisierung. Wenn du auf YouTube suchst, gehen die Suchwörter an Google. Die Anmeldung läuft über ein
  Google-Cloud-Projekt, das du selbst anlegst; unter Windows liegen dessen Client-ID und Clientschlüssel in der
  lokalen Datenbank. Videos laufen im offiziellen YouTube-Player; nichts wird heruntergeladen. Die Anmeldung liegt
  unter Windows in der Anmeldeinformationsverwaltung, unter Android bei den Google Play-Diensten.
- **Synchronisierung** (nur wenn eingerichtet): Playlists, Favoriten, Wiedergabezähler, Songtext-Korrekturen,
  Einstellungen und die Titellisten der Geräte liegen im Ordner `musiccore/` **deiner eigenen** Nextcloud;
  Musikdateien nur, wenn du das Hochladen einschaltest. Das App-Passwort liegt in der Windows-
  Anmeldeinformationsverwaltung bzw. verschlüsselt mit einem Android-Keystore-Schlüssel. YouTube-Daten werden nicht
  synchronisiert.
- **Trennen** widerruft den Zugriff bei Google und löscht alle YouTube-Daten. Zugriff entfernen geht auch unter
  [security.google.com/settings/security/permissions](https://security.google.com/settings/security/permissions).
- Fragen: [E-Mail]. In der EU gelten die Rechte der DSGVO.
