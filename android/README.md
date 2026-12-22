# Android app (APK) for THE SYSTEM — Training

A [Capacitor](https://capacitorjs.com) wrapper that bundles `../workout` (including all
exercise photos) into an offline Android app. The ready-made APK is in `../apk/`. Native features used: haptics, local notifications (rest timer, reminders), keep-awake, filesystem + share (backup export), app (back button).

## Build

Needs Node 20+, JDK 21 and the Android SDK (platform 35, build-tools 35).

```sh
npm install
npm run sync                      # copies ../workout into www/ and into the Android project
cd android && ./gradlew assembleRelease
# → android/app/build/outputs/apk/release/app-release.apk
```

## Signing

Release builds are signed when `keystore.properties` sits next to this README:

```
storeFile=../../training-release.keystore
storePassword=…
keyAlias=training
keyPassword=…
```

The keystore and its properties file are **not in git** (see `.gitignore`). Keep your copy
safe: an update must be signed with the same key, otherwise Android refuses to install it
over the old app, and uninstalling first deletes the data stored in the app.

When releasing a new version, raise `versionCode` and `versionName` in `android/app/build.gradle`.
