# Muppet Tuner

**A guitar tuner for dilettantes, not experts.** It's free, it has no ads, no
settings and no account, and it works.

If you want alternate tunings, a configurable reference pitch, cents-accurate
strobe displays or a spectrum analyser, this is not your app, and that's fine:
there are good ones out there. This is for people who own a guitar, can't tell
by ear whether it's in tune, and want a phone to just tell them.

## What it does

One screen. Standard tuning only (E A D G B e, A = 440 Hz).

- **Pluck a string.** The needle shows how flat (left) or sharp (right) it is.
  Green means you're within 5 cents, which is in tune.
- **The row of letters** under the dial shows which string it thinks you're
  playing. High E is written as a lowercase "e", like in guitar tabs.
- **If a string is way off,** so far that the app mistakes it for its
  neighbour, **tap that string's letter to lock** the tuner to it. Past the
  edge of the dial the readout tells you to `tighten` or `loosen`. Tap the
  letter again to unlock.
- **Strum all six open strings** to check the whole guitar at once: each
  string turns green or red, and you get **In tune ✓** when they all pass.

That's everything.

## Honest caveats

- **No app store listing.** Download the APK from
  [Releases](https://github.com/hammockman/guitar-tuner-for-muppets/releases/latest)
  (rebuilt automatically from every commit), open it on your phone, and let
  Android install it. Or build it yourself; instructions below.
- **It's mostly been tested on one phone** (an OPPO A60, Android 16) **and one
  cheap guitar.** Phone microphones vary. If the needle twitches in a quiet room
  or ignores soft plucks, see *Tweaking* below.
- **Android 8.0 or newer.** It needs microphone permission, and that's the only
  permission it asks for. Audio never leaves your phone.
- The strum check is a bit less precise than single-string tuning. It passes
  strings within ±12 cents, which is plenty for chords to sound right.

## Building it

You need the [Android SDK](https://developer.android.com/studio) (Android Studio
installs it, or use the command-line tools) and a JDK, version 17 to 21. You
don't need to install Gradle.

### Gradle in five minutes

**Gradle** is the build tool. It reads the `*.gradle.kts` files (Kotlin code
that *describes* the build), downloads what's needed, compiles the code and
produces an APK.

- **`./gradlew`** (the *wrapper*) is a tiny script that downloads the exact
  Gradle version this project needs and runs it. Always use `./gradlew`, never
  a system-wide `gradle`.
- The first run is slow while it downloads things. After that, builds take
  seconds.
- **If your default Java is newer than 21**, point Gradle at an older one by
  adding `org.gradle.java.home=/path/to/jdk-21` to `~/.gradle/gradle.properties`.
- Tell it where your Android SDK is: create `local.properties` in the project
  folder containing `sdk.dir=/path/to/Android/Sdk`. Android Studio does this
  for you.

| File | What it's for |
|---|---|
| `settings.gradle.kts` | Project name, its modules (`:app`), and where to download plugins and libraries |
| `build.gradle.kts` | Plugin versions: the Android Gradle Plugin and Kotlin |
| `app/build.gradle.kts` | The app itself: package id, Android versions, build types |
| `gradle.properties` | Settings for Gradle itself |
| `local.properties` | Where *your* Android SDK is. Machine-specific, never committed |
| `gradlew`, `gradle/wrapper/*` | The wrapper |

Gradle work comes in **tasks**, which you run with `./gradlew <task>`:

```sh
./gradlew test            # run the unit tests (on your computer, no phone needed)
./gradlew assembleDebug   # build app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug    # build and install onto a connected phone
./gradlew assembleRelease # small optimised APK (~40 KB) in app/build/outputs/apk/release/
./gradlew lint            # Android's static checks
./gradlew clean           # delete build output
```

Your own release builds are signed with your local debug key, so you can
sideload them. (The published APK is built by GitHub Actions,
`.github/workflows/build-apk.yml`, and signed with a key kept in repo secrets.
Android won't install one over the other: uninstall first if you switch.)

### Getting it onto your phone

**Simplest:** copy the APK to your phone however you like and tap it to
install. Android will ask you to allow installs from that app.

**Over USB, with adb:**
1. On the phone, go to Settings → About phone and tap **Build number** 7 times
   to unlock Developer options. Then turn on **USB debugging** in
   Developer options.
2. Plug the phone in and accept the "Allow USB debugging?" prompt.
3. `adb devices` should list it. Then `./gradlew installDebug`.

**Over Wi-Fi:** turn on Developer options → **Wireless debugging** → *Pair
device with pairing code*, then run `adb pair <ip:port>` and
`adb connect <ip:port>`. Some phones (ColorOS, for one) keep dropping the
connection. If yours does, once you're connected run `adb tcpip 5555`: the phone
then listens on fixed port 5555 until it reboots. Then
`scripts/phone-link.sh <phone-ip>` reconnects automatically whenever the link
drops.

## How it works

- `AudioLoop` reads the microphone (44.1 kHz, using the raw `UNPROCESSED`
  source where the phone has one) into a sliding 4096-sample window, about 21
  times a second.
- `YinPitchDetector` finds the pitch between 70 and 400 Hz using the
  [YIN algorithm](http://audition.ens.fr/adc/pdf/2002_JASA_YIN.pdf). Unlike a
  plain FFT peak, it isn't fooled by the low E's weak fundamental.
- `Tuner` adds a noise gate, skips the first ~90 ms of each pluck, smooths
  with a median of the last 5 readings, and picks the nearest string with
  hysteresis so it doesn't flicker between strings. It also folds back octave
  jumps, because a fading low string can read at double its pitch.
- `StrumChecker` runs after every pluck. It takes an FFT of the sound from 0.4
  to 1.4 s after the pluck and measures the peak near each string's expected
  pitch. B and high e are measured by their 2nd harmonic, because low E's
  overtones sit right on their fundamentals. If five or more strings are
  audible, it counts as a strum.
- `DialView` draws the whole UI on a Canvas.

The tests (`./gradlew test`) cover synthetic tones and real recordings of a
guitar, in `app/src/test/resources/recordings/`.

### Tweaking

The constants at the bottom of `Tuner.kt` are the ones worth adjusting for a
different phone. The main one is `SILENCE_RMS`: raise it if the needle twitches
in a quiet room, and lower it if soft plucks don't register.

**Debugging aids (debug builds only):** hold a finger on the screen to save the
last 8 seconds of audio as a WAV file, then fetch it:

```sh
adb shell run-as com.muppets.tuner ls files/recordings
adb exec-out run-as com.muppets.tuner cat files/recordings/<name>.wav > x.wav
```

Set `DEBUG_LOG = true` in `AudioLoop.kt` to log every frame's level and pitch
(`adb logcat -s MuppetTuner`).

## Licence

[Zero-Clause BSD](LICENSE): do whatever you like with it. You don't even need
to credit anyone. There's no warranty.
