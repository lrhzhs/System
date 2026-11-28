# Arbeitszeit – Stempeluhr fürs Handy

Ein- und ausstempeln, die Arbeitszeit live mitlaufen sehen und erinnert werden,
wenn du deine **Tages-** oder **Wochengrenze** erreichst oder überschreitest.

## Funktionen
- **Einstempeln / Pause / Ausstempeln** mit einem Tipp – die Zeit läuft sofort sichtbar mit (heute, Woche, aktuelle Sitzung).
- **Eigene Grenzen**: täglich (z. B. `8:00`) und wöchentlich (z. B. `40:00`), einstellbar unter *Einstellungen*.
- **Erinnerungen**: Vorwarnung X Minuten vorher, Meldung beim Überschreiten, auf Wunsch alle X Minuten wiederholt,
  solange du über der Grenze eingestempelt bist. Mit Benachrichtigung, Ton und Vibration.
- **Prognose**: „Tagesgrenze erreicht um 16:42“.
- **Kalender-Wecker**: Ein Tipp legt einen Termin mit Alarm für den Zeitpunkt der Tagesgrenze an.
- **Verlauf** pro Woche mit Balken je Tag, Einträge ändern, löschen oder nachtragen.
- **Export** als CSV (Excel) und Backup/Wiederherstellen als JSON. Alle Daten bleiben auf dem Gerät.

## Aufs Handy bringen
1. Den Ordner `arbeitszeit/` per HTTPS bereitstellen, z. B. mit GitHub Pages
   (Repo → *Settings → Pages* → Branch wählen, Ordner `/ (root)`).
   Adresse dann: `https://<benutzername>.github.io/<repo>/arbeitszeit/`
2. Auf dem Handy öffnen:
   - **Android/Chrome:** Menü ⋮ → *Zum Startbildschirm hinzufügen*.
   - **iPhone/Safari:** Teilen → *Zum Home-Bildschirm*. (Auf dem iPhone gehen Benachrichtigungen nur so.)
3. App öffnen, einstempeln, Benachrichtigungen erlauben. Unter *Einstellungen → Testen* prüfen.

## Wichtig zu den Erinnerungen
Eine Web-App kann nur Benachrichtigungen schicken, solange das Handy sie laufen lässt.
Ist die App komplett geschlossen, kommt die Meldung erst, wenn du sie wieder öffnest.
Für eine **garantierte** Erinnerung nach dem Einstempeln auf
*„Wecker für Tagesgrenze im Kalender eintragen“* tippen – dann klingelt der Kalender des Handys.

## Android-App (APK)
Im Ordner `arbeitszeit-android/` steckt dieselbe App als echte Android-App (Capacitor).
Vorteil: Die Erinnerungen werden beim Einstempeln **im Android-System vorgemerkt** und kommen
pünktlich, auch wenn die App geschlossen ist oder das Handy neu startet.

APK selbst bauen (Node 22, JDK 21, Android SDK mit Plattform 36):
```bash
cd arbeitszeit-android
npm install
npx cap sync android
cd android && ./gradlew assembleRelease   # -> app/build/outputs/apk/release/app-release.apk
```
Zum Signieren `keystore.properties` und die Keystore-Datei neben `package.json` legen
(nicht im Repo). Updates müssen mit demselben Schlüssel signiert sein, sonst muss die App
erst deinstalliert werden – dabei gehen die Daten verloren (vorher Backup speichern!).
