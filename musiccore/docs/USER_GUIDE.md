# MusicCore user guide

MusicCore is FocusForest's music player. It plays your own music files, your YouTube playlists (optional) and
follows your focus sessions. It works offline, shows no ads and collects nothing.
German version: [BENUTZERHANDBUCH.md](BENUTZERHANDBUCH.md).

## Getting started

1. Open **Settings → Music folders**.
   - **Windows**: "Add folder" and choose where your music is (e.g. `Music`).
   - **Android**: tap **Find music on this phone** (also shown while the library is empty) and allow access to
     "Music and audio". MusicCore adds every folder that holds music and reads it. **Choose folder** opens Android's
     folder picker for a folder of your own (phone storage or SD card).
2. MusicCore reads the folder (formats: MP3, FLAC, M4A, OGG, WAV). When you add or change files later, press
   **Scan now** (Settings → Music folders). Your files are never changed.
3. Find your songs under **Songs**, **Albums** and **Artists**. The search box searches titles, artists and albums.

## Home

**Home** is the first page:

- **Shuffle**, **Your daily mix** and the **Library** one tap away.
- **Your mixes**, mixed fresh every day: *Your daily mix* (favourites, much-played and new songs; songs you just heard
  less often), *Artist & similar* (the artist plus songs of the same genre), *Your favourites*, mixes by genre and decade
  (e.g. "90s") and *Never played*. A mix stays the same for the whole day.
- Rows **Recently played**, **Recently added**, **Most played** and **Rediscover** (favourites you haven't heard for
  over a month). Tap to play; ⋮ (or right-click) opens the song menu.
- **Your week**: listening time of the last 7 days compared with the week before, a bar per day (tap for the numbers),
  how many days in a row you listened and your top artists. The stats count from version 0.13 on and stay on the device.

## Playing

- Click a song to play it and the list around it. The bar at the bottom shows the song, playback position, shuffle, repeat and
  volume.
- **Now playing screen**: tap or click the song in the bar. It shows the cover large (if the file has one, or there is a
  `cover.jpg` / `folder.jpg` in its folder), with **back 5 s**, previous, play/pause, next and **forward 5 s** underneath
  (on the PC also the arrow keys ← →). At the top right, the **sleep timer** (moon; shows the time left). Plus:
  - **Repeat: Off / All songs / This song**. "All songs" starts the list or playlist again after the last song;
    "This song" plays the current one again and again.
  - buttons with a symbol and a word underneath: **Shuffle** (on/off), **Favorite**, **Playlist** (add the song to a
    playlist or make a new one), **Sleep timer** (shows the time left), **Equalizer**, **Lyrics**, **Queue** and
    **More** (play next, identify song …). Green means it is on.
  - **Devices** at the top right, and on the PC the volume.
  The arrow at the top left, Esc or swiping down goes back. On the PC, the space bar plays or pauses.
- **Swipe control**: on the big cover, swipe left = next song, right = previous, down = close the screen. In the bar at
  the bottom, swiping left/right changes the song and swiping up opens the now playing screen. On a PC, drag with the
  mouse. To turn it off: Settings → Swipe gestures.
- The **⋯** menu on a song: play next, add to the queue, add to a playlist, favorite, lyrics, identify song.
- **Queue**: what plays next. Tap a song to play it; drag the grip ⠿ to move it; swipe it to the left to remove it
  (on the PC also the ×).
- **Autoplay** (at the bottom of the queue and in Settings; on): when the list ends and repeat is off, similar music
  plays on – the same artist first, then the same style, nothing that just played. Next on the last song does the same.
- Media keys and the Windows media overlay work; on Android, the notification and the lock screen show the controls,
  and music keeps playing with the screen off.

## Playlists

**Playlists → New playlist**. Add songs from the ⋯ menu. Rename, delete and reorder in the playlist view.
With sync on, a playlist can contain songs that are only on your other device; they are shown greyed out (see "Sync").

## Sound

- **Equalizer** (Settings): 10 bands, presets (Bass boost, Vocal, Focus (soft), …) and preamp.
- **Sleep timer** (Settings): after 15–90 minutes or at the end of the song, the music fades out and pauses.

## Lyrics

Open a song's lyrics from the ⋯ menu or the bar at the bottom. Synced lyrics scroll with the song; fullscreen
mode is for reading along. At the top: **back 5 s**, play/pause and **forward 5 s**; tap a line to jump to it.

Where they come from: the file itself, a `.lrc` file next to it, text you paste, and, if you allow it,
**LRCLIB** (Settings → Lyrics → "Search lyrics online"; sends title, artist, album and length). If lyrics from the internet don't quite fit
the recording (another version of the song), shift them with the **−** and **+** buttons at the bottom (0.25 s each);
MusicCore remembers it for that song. Lyrics are copyrighted: MusicCore only shows them to you.

On Windows, lyrics can also be **transcribed** from the audio with faster-whisper (install it separately and turn it on in
Settings → Lyrics). It runs on your PC and takes a while.

## Identify a song

⋯ → **Identify song** sends an audio fingerprint (not the music) to AcoustID and shows the matches from MusicBrainz.
Choosing one changes how MusicCore shows the song, not the file. It needs an AcoustID key (built in, or your own under Settings → Lyrics).

## YouTube (optional)

**Play a link** (no sign-in): paste the link of a video or playlist at the top of the YouTube tab (YouTube app:
Share → Copy link) and tap **Play**. It plays in YouTube's official player, which stays visible; your music pauses.
The last links are kept for 30 days.

**Your own playlists and YouTube search** (sign-in):

0. **Set up once** (about 10 minutes, free): Google only allows the sign-in through your own Google Cloud project. The
   YouTube tab walks you through it (create a project, enable "YouTube Data API v3", publish the app, create a client).
   On the PC you then enter the **client ID** and **client secret** in the YouTube tab. On the phone the guide (under
   "Sign-in doesn't work?") shows the **package name** and the **SHA-1 fingerprint** to copy; nothing is entered in the app.
1. **YouTube → Connect with Google** and sign in with Google. MusicCore asks only for read access to your YouTube account.
2. Your playlists and liked videos appear. Videos play in YouTube's official player, which must stay visible
   (YouTube's rule). Nothing is downloaded.
3. If you have a song as a file too, ⋯ → **Link to local file …** plays the file instead (better sound, works
   offline). **Find local files** does this for a whole playlist where the match is clear.
4. **Search YouTube**: type, tap a result, and it plays in the YouTube player at the top. Each search uses about 1% of
   your Google project's (free) daily quota.

**Disconnect** revokes MusicCore's access at Google and deletes all YouTube data from the device. YouTube data
that has not been used for 30 days is deleted automatically.

## Sync between PC and phone (optional)

Uses your **Nextcloud** (the same one FocusForest syncs with). In Settings → Sync, enter the server address, your user name and an
**app password** (Nextcloud → Settings → Security → "Create new app password"). Then playlists, favorites, play counts,
lyrics fixes, the equalizer and focus-mode settings stay the same on all your devices. Changes made on two devices at
once are merged; the sync log says what was decided.

**Copy all songs between my devices** (turn it on on both): every song of each device goes to your Nextcloud and
from there to the other devices, so the PC has the phone's songs and the phone has the PC's. Downloaded songs are in
`Music\MusicCore` on Windows and in the app's own storage on Android, and appear in the library. It needs space in
the Nextcloud and on each device; on the phone, best use Wi-Fi.

**Devices** (the screen icon at the top on phones, the Devices tab on the PC) shows what plays on your other devices,
with play/pause, previous and next for that device, and **Continue here**: the song moves to this device at the same
position and pauses there. Commands arrive within a few seconds (MusicCore checks your Nextcloud every 4 seconds while
a Devices view is open somewhere, every 20 seconds otherwise).

Without "copy all", music files are not uploaded unless you turn on **Also upload music files**. Then a song that is missing on one device can be
downloaded there ("Download missing" in the playlist). Only use this for music you own, for your private use, and don't share that Nextcloud folder.

**Disconnect** stops syncing on this device and forgets the password; nothing is deleted.

## Focus mode

MusicCore follows FocusForest's timer. In **Settings → Focus mode**, choose for each session type what the music does:

| Session | Default | Choices |
|---|---|---|
| Focus | Play playlist (the last used one, or one you choose) | Play playlist · Keep playing · Play quieter · Pause · Do nothing |
| Review | Keep playing | (same) |
| Short break | Pause | (same) |
| Long break | Pause | (same) |

- **Play playlist** with "Last used" plays whatever you played last in that session type. Pick a playlist from your
  own or your YouTube playlists to always use that one. "Shuffle" mixes it.
- When the same playlist comes back (after a break), it **continues where it stopped**. Untick the option to start it over.
- **Play quieter** lowers the volume to the share you set (default 30 %). Changes fade (default 1.5 s).
- Pausing the timer pauses the music; resuming resumes it.
- If you change the volume yourself during a session, MusicCore keeps your choice.
- Turn focus mode off to control the music only by hand.

FocusForest plays its own relaxation sounds in breaks. Keep breaks on "Pause" if you don't want both at once.

## Phone layout

On a phone (or a narrow window) the sections are at the bottom: Home, Library (Songs, Albums, Artists), Playlists,
YouTube and Queue; the gear at the top right opens Settings. MusicCore ignores Android's text size setting so the layout fits the
screen.

## Language and look

MusicCore follows FocusForest's language (German or English) and colours. In the standalone app, the language is in Settings.

## Privacy

No telemetry and no ads. MusicCore goes online only for what you turn on: lyrics search (LRCLIB), song recognition (AcoustID,
MusicBrainz), YouTube, and your Nextcloud. Passwords and sign-ins are kept by Windows Credential Manager or the Android
Keystore. Details: [PRIVACY.md](PRIVACY.md).

## Problems

| Problem | What to do |
|---|---|
| Songs missing after adding a folder | Wait for the scan to finish (progress in Settings), or press "Scan now". Only MP3, FLAC, M4A, OGG and WAV are read. |
| Android finds no songs | Allow "Music and audio" access for the app in Android settings. |
| No sound on Windows | Check the output device in Windows; MusicCore uses the default device. |
| YouTube says "not yet enabled for this app" (phone) | The Android client in your Google project is missing or has a different package name/SHA-1 than the guide in the YouTube tab shows. Wait a few minutes after saving at Google. Playing links works without it. |
| YouTube asks to connect again after 7 days | Your Google project is still in test mode: "Google Auth Platform → Audience" → "Publish app". |
| Google shows "Google hasn't verified this app" | Normal for your own project: "Advanced" → "Go to MusicCore". |
| Sync: "refused the user name or app password" | Create a new app password in Nextcloud; your normal password is not accepted. |
| Sync: "Another device uses a newer MusicCore" | Update MusicCore on this device. |
| Songs of the other device do not come | "Copy all songs" must be on on **both** devices; the other device uploads first (progress in its Settings → Sync). |
| "Identify song": AcoustID refused the key | Use an *application* key from acoustid.org/new-application, not the personal user API key. |
| Focus mode does nothing | Check that it is switched on and that the session's rule isn't "Do nothing". "Play playlist" needs a playlist (or one played before in that session type). |
