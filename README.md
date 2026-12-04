# SoundAlerts

[Русский](README.ru.md)

An Android app (Kotlin + Jetpack Compose, Material 3) that keeps repeating a sound until the phone is unlocked:

- **Battery** — while charging, the battery reaches the set level (100% by default): the sound plays at once and then
  every period; the repeats stop when the charger is unplugged.
- **Calls** — a missed call: the first sound plays one period after the call.
- **SMS** — an incoming SMS.
- **Telegram** — a notification from Telegram (or a fork: Telegram X, Nekogram, exteraGram and others), read through
  notification access.

Each tab has an on/off switch, the period (minutes, 10 by default), the number of repeats (10 by default) and its own
audio file. Unlocking the phone stops every sound and every countdown. Events that arrive while the phone is unlocked
and the screen is on do not start a series (a battery event plays a single sound).

- `applicationId`: `com.pavlinmavlin.soundalerts` (debug: `.debug`)
- minSdk 26, targetSdk 36, compileSdk 37; Gradle 9.7.1, AGP 9.4.0, Kotlin 2.4.10

## Building

```
./gradlew assembleDebug assembleRelease
```

The release APK is signed when the Gradle properties (`~/.gradle/gradle.properties`) define `storeFile`,
`storePassword`, `keyAlias` and `keyPassword`; otherwise it is built unsigned.
