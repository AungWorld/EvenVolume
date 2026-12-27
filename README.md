# EvenVolume

[![Latest release](https://img.shields.io/github/v/release/AungWorld/EvenVolume?color=2ea043&label=release)](https://github.com/AungWorld/EvenVolume/releases/latest)
[![Licence: MIT](https://img.shields.io/badge/licence-MIT-blue.svg)](LICENSE)
[![Android 9+](https://img.shields.io/badge/Android-9%2B%20(API%2028%2B)-3ddc84.svg?logo=android&logoColor=white)](#6-limitations-caveats-and-troubleshooting)

**EvenVolume keeps your TV's volume steady.** It turns down explosions, loud music and adverts,
lifts quiet dialogue a little and catches sudden peaks with a limiter — no remote needed, and
without changing the TV's volume setting.

It is a small, dependency-free **Android TV / Google TV** app built on Android's own
`DynamicsProcessing` audio effect (Android 9 / API 28 and newer).

- **One remote-friendly screen:** **On/Off** plus three levels — **Light**, **Medium**, **Night**.
  Toggle or switch level at any time; it applies instantly.
- **Always honest about what it is doing:** the screen shows whether it is processing through the
  **global output**, **per-app audio sessions**, is **paused**, or is **not supported** on the TV.
- **Runs quietly in the background:** foreground service with a status notification, restarts
  after a TV reboot (if left On) and remembers the chosen level.
- **Warns about passthrough audio:** HDMI ARC/eARC, optical and other digital outputs can carry
  Dolby/DTS bitstream that bypasses Android's mixer; EvenVolume shows an amber warning when it
  detects one.
- **No ads, no analytics, no `INTERNET` permission, no microphone (`RECORD_AUDIO`) permission.**
  The only permissions are for attaching an audio effect, the foreground service, restarting at
  boot and showing the status notification.
- **Tiny:** pure Kotlin + platform APIs, no AndroidX/Material/Play services — the APK is under 1 MB.

Tested on **Android 14** (Google TV emulator and a **Philips 65PUT7129/98** with built-in
speakers).

**Download:** [`EvenVolume-1.0.1.apk`](https://github.com/AungWorld/EvenVolume/releases/download/v1.0.1/EvenVolume-1.0.1.apk)
from the [latest release](https://github.com/AungWorld/EvenVolume/releases/latest), or use the copy in
[`dist/`](dist/EvenVolume-1.0.1.apk).

## Screenshots

| Global output (recommended) | Paused | Per-app fallback |
|---|---|---|
| ![Global output mode: Active · All apps, Medium level](docs/screenshot-main.png) | ![Paused: processing Off, level remembered](docs/screenshot-paused.png) | ![Per-app fallback mode: YouTube session attached](docs/screenshot-perapp.png) |

The first screenshot is from a Philips 65PUT7129/98 (Google TV, Android 14) with the app
attached to the TV's main audio mixer. The other two are from an Android 14 Google TV emulator
showing the paused state and the per-app fallback path.

---

## 1. What is in this repository

```
EvenVolume/
├── README.md                      ← this file
├── LICENSE                        ← MIT licence
├── docs/
│   ├── screenshot-main.png        ← global output mode, Medium level (real TV)
│   ├── screenshot-paused.png      ← paused state, level remembered
│   └── screenshot-perapp.png      ← per-app fallback mode
├── dist/
│   └── EvenVolume-1.0.1.apk       ← ready-to-install APK (signed, debug certificate)
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradlew / gradlew.bat
├── gradle/wrapper/                ← Gradle 8.10.2 wrapper
└── app/
    ├── build.gradle.kts           ← compileSdk 35, targetSdk 35, minSdk 26, Kotlin 2.0.21
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml    ← permissions, TV launcher entry, service, receivers
        ├── java/com/example/evenvolume/
        │   ├── MainActivity.kt           ← the single TV screen (plain Android widgets)
        │   ├── VolumeService.kt          ← foreground service: global → per-app fallback
        │   ├── DspEngine.kt              ← all DynamicsProcessing configuration
        │   ├── VolumePreset.kt           ← Light / Medium / Night numbers (tune here)
        │   ├── Prefs.kt                  ← remembers On/Off + level locally
        │   ├── AudioOutputMonitor.kt     ← detects HDMI/ARC/optical outputs for warnings
        │   ├── BootReceiver.kt           ← restarts the service after reboot/update
        │   └── SessionAnnounceReceiver.kt← standard audio-session broadcasts
        └── res/                   ← layout, colours, drawables, banner, launcher icons
```

There are **no third-party libraries** (no AndroidX, no Material, no Play services), so the
APK is under 1 MB and has no networking code at all.

---

## 2. How the app decides what to do

EvenVolume tries two methods in order and states clearly on screen which one is active.

### Method 1 (preferred): Global output

1. It asks Android for the `DynamicsProcessing` effect and attaches it to **audio session 0**
   (the TV's main audio mixer).
2. If Android grants control and the effect switches on, the status pill shows
   **“Active · All apps”** and the card says **Global output · all apps**.
3. One effect then covers every app playing through the TV's normal mixer, and changing level
   applies immediately.

### Method 2 (fallback): Per-app sessions

If session 0 is refused (some TV firmware only lets system apps use it), EvenVolume:

1. Listens for the standard Android broadcasts
   `OPEN_AUDIO_EFFECT_CONTROL_SESSION` / `CLOSE_AUDIO_EFFECT_CONTROL_SESSION`.
2. Creates a separate `DynamicsProcessing` effect for each app's audio session.
3. Shows **“Active · Per-app”** and lists the apps it is attached to (for example
   *Per-app sessions · 1 active — YouTube*).

**Important limitation:** in this fallback mode, only apps that announce their audio session
are processed. Many players do (for example apps using standard `ExoPlayer`/`MediaPlayer`
playback), but some streaming, DRM or bitstream apps never announce sessions and cannot be
reached this way without root. The screen says this plainly when per-app mode is active.

### If neither works

- Android 8.x (API 26–27): the app installs and opens, but shows **“Android 9 or newer is
  required”** because `DynamicsProcessing` only exists from Android 9 (API 28).
- Android 9+ without the effect: **“This TV doesn't offer DynamicsProcessing”**.
- Effect listed but session 0 and per-app registration both fail: **“Audio processing is
  blocked on this TV”**.

### Output warnings (always visible when relevant)

Android does not reveal whether a TV/soundbar/receiver is decoding Dolby or DTS itself. It
does reveal digital outputs (HDMI, HDMI ARC/eARC, optical/coaxial, network audio). When one
is in use, an amber banner warns that **bitstream / passthrough audio bypasses Android's mixer
and cannot be processed**, and recommends setting the TV's *Digital Audio Out / audio format*
to **PCM** (or turning Dolby/DTS bitstream off). If no output is detected at all, a banner
says so.

---

## 3. Build it yourself in Android Studio (beginner steps)

You only need this section if you want to change something or build on your own computer.
The ready APK in `dist/` already works.

### 3.1 Install the tools

1. Install **Android Studio** (any recent version; this project uses Android Gradle Plugin
   8.7.3 and Gradle 8.10.2, which the wrapper downloads automatically).
2. On first start, let Android Studio finish its **Setup Wizard** (choose “Standard”).
3. Open **Tools → SDK Manager** (or the SDK Manager icon in the toolbar):
   - **SDK Platforms** tab: tick **Android 15.0 (“VanillaIceCream”) / API Level 35**.
   - **SDK Tools** tab: tick **Android SDK Build-Tools 35.0.0** (or newer 35.x) and
     **Android SDK Platform-Tools**. Click **Apply / OK** and accept licences.

### 3.2 Open and sync the project

1. Start Android Studio → **File → Open…**
2. Select the **`EvenVolume`** folder (the one containing `settings.gradle.kts` and `app/`),
   not the `app` folder itself. Click **OK**.
3. Wait for **Gradle Sync** to finish (progress bar at the bottom). The first sync may take
   a few minutes while Gradle downloads.
4. If sync complains about the JDK, go to
   **Android Studio → Settings → Build, Execution, Deployment → Build Tools → Gradle**
   (macOS: **Android Studio → Preferences… → Build, Execution, Deployment → Build Tools →
   Gradle**) and set **Gradle JDK** to **Embedded JDK (17)** or any installed **JDK 17**.
5. If Android Studio asks for an SDK location, point it at your Android SDK folder
   (usually `~/Library/Android/sdk` on macOS, `C:\Users\<you>\AppData\Local\Android\Sdk` on
   Windows, `~/Android/Sdk` on Linux).

### 3.3 Build the APK

**Easiest:** menu **Build → Build App Bundle(s) / APK(s) → Build APK(s)**. When it finishes,
click **locate** in the notification. The debug APK is at:

```
app/build/outputs/apk/debug/app-debug.apk
```

**Release variant** (same code, also installable; for personal sideloading the release build
is signed with your local debug certificate, which is fine for a TV in your home):

1. Open **Build → Select Build Variant…** (or the *Build Variants* tool window) and choose
   **release** for the `:app` module.
2. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
3. Output: `app/build/outputs/apk/release/app-release.apk`.

**Command line alternative** (needs JDK 17 and the SDK installed):

```bash
cd EvenVolume
./gradlew assembleDebug        # or: ./gradlew assembleRelease
```

On Windows use `gradlew.bat assembleDebug`. If `ANDROID_HOME` is not set, create a file
`local.properties` in the project folder containing `sdk.dir=/path/to/Android/Sdk`.

> **Important about signing keys:** `dist/EvenVolume-1.0.1.apk` was signed with the debug
> certificate of the machine that built it. A build made on *your* computer uses a different
> debug certificate. Android refuses to update an installed app with an APK signed by a
> different key, so **uninstall the old copy first** (TV: Settings → Apps → EvenVolume →
> Uninstall) before installing a newly built APK. For a permanent signing key you can share
> between computers, create your own keystore (Android Studio: **Build → Generate Signed App
> Bundle / APK…**) and keep that keystore file safe.

---

## 4. Install the APK on your TV

You can use the APK already built in `dist/EvenVolume-1.0.1.apk`, or your own build from
section 3.

### Option A — ADB (most reliable)

1. On the TV, open **Settings → System → About** (wording varies by brand) and click
   **Build** 7 times to unlock **Developer options**.
2. In **Developer options**, enable **USB debugging** and/or **Network debugging / ADB
   debugging** (some Google TV / Android TV models also have “Debug over network”).
3. Find the TV's IP address in **Settings → Network & Internet** (e.g. `192.168.1.50`).
4. On your computer:

   ```bash
   adb connect 192.168.1.50:5555
   ```

   Accept the “Allow USB debugging?” prompt on the TV with the remote. Then:

   ```bash
   adb install -r dist/EvenVolume-1.0.1.apk
   ```

   (Use the path to your own build if you built one.) To verify permissions afterwards:
   `adb shell dumpsys package com.example.evenvolume | grep -i permission`.

### Option B — Downloader app (no computer cable needed)

1. Put `EvenVolume-1.0.1.apk` somewhere the TV can reach, for example serve it from your
   computer on the same Wi-Fi:

   ```bash
   cd EvenVolume/dist
   python3 -m http.server 8000
   ```

2. Find the computer's IP (`ipconfig getifaddr en0` on macOS, `ipconfig` on Windows,
   `hostname -I` on Linux). Example: `192.168.1.20`.
3. On the TV, install **Downloader** (by AFTVnews) from the Play Store, open it, and enter:

   ```
   http://192.168.1.20:8000/EvenVolume-1.0.1.apk
   ```

4. Allow Downloader to install unknown apps when prompted, then install the APK.

### Option C — Send Files to TV / USB drive

- Install **Send Files to TV** on both the TV and a phone/computer, send the APK, then open it
  with a TV file manager.
- Or copy the APK to a USB drive, plug it into the TV, open a file manager (e.g. *File
  Commander* from the Play Store) and select the APK. Allow “install unknown apps” for that
  file manager when asked.

### First launch

1. Open the TV's apps row and select **EvenVolume** (it has a TV banner and a leanback
   launcher entry).
2. On Android 13+ the TV asks to **allow notifications** — choose Allow so the status
   notification is visible. Processing works even if you decline.
3. The screen shows the **PROCESSING On/Off** card, **Light / Medium / Night** cards, a
   **status pill** at the top right, and a **HOW IT'S WORKING** card.
4. Use the remote: **D-pad** to move the focus ring, **OK / Enter** to toggle or choose a
   level, **Back** to leave the screen. EvenVolume keeps running in the background.
5. Pressing **OK** on the On/Off card pauses audio processing without forgetting the chosen
   level; pressing it again resumes.

---

## 5. What you will see on screen

| Status pill | Meaning |
|---|---|
| **Active · All apps** (green) | Global output mode: one effect on the TV's main mixer (session 0). Best case — covers every app using the normal audio path. |
| **Active · Per-app** (blue) | Session 0 was refused. Each app that announces its audio session gets its own effect. The card lists how many sessions and which apps. “Waiting for an app” means no app has announced playback yet — start a video with the remote. |
| **Paused** (grey) | Processing is switched off from the On/Off card. The effect stays attached but disabled, so turning it back on is instant. |
| **Starting…** (grey) | The service is still attaching the effect (normally less than a second). |
| **Not supported** (red) | Android is older than 9, the TV lacks `DynamicsProcessing`, or the firmware blocked both methods. The HOW IT'S WORKING card explains which one. |

An amber banner appears below that card when the output is digital (HDMI / soundbar /
receiver / optical) or when no output is detected — see the limitations below.

### The three levels (1.0.1: tuned for built-in TV speakers)

Version 1.0.1's bundled starting points were chosen for **built-in flat-panel TV speakers**
such as the 2 × 8 W speakers on the Philips 65PUT7129/98. Compared with a soundbar/receiver
setup they cut the bass a little more, keep the speech lift gentler (small drivers can sound
shouty with a big 4 kHz boost) and use 2–3 dB less makeup gain so the speakers stay clean.
The exact numbers live in `VolumePreset.kt`.

| Level | Feel | Starting point (`VolumePreset.kt`) |
|---|---|---|
| **Light** | Gentle smoothing for news and everyday TV | threshold −22 dBFS, ratio 2:1, makeup +6 dB, attack 30 ms, release 400 ms, limiter −1 dBFS, speech lift +0.8 dB, bass cut −1.5 dB |
| **Medium** | Balanced default for movies and shows | threshold −28 dBFS, ratio 3:1, makeup +10.5 dB, attack 25 ms, release 330 ms, limiter −1.5 dBFS, speech lift +1.5 dB, bass cut −3 dB |
| **Night** | Strongest calm for late-night viewing | threshold −34 dBFS, ratio 4.5:1, makeup +15 dB, attack 22 ms, release 280 ms, limiter −2 dBFS, speech lift +2.2 dB, bass cut −4.5 dB |

Limiter ratio is 12:1 (Light), 16:1 (Medium) and 20:1 (Night).

Inside Android's `DynamicsProcessing` the signal path is:

```
input gain → pre-EQ (gentle bass cut + speech lift) → 3-band compressor → linked stereo limiter
```

- **threshold** = level above which loud sound is turned down. Lower = more is compressed.
- **ratio** = how hard sound above the threshold is compressed (4:1 means 4 dB over the
  threshold becomes 1 dB over).
- **makeup** = gain added after compression; this is what lifts quiet dialogue (and is the
  main “loudness” control).
- **attack / release** = how fast the compressor reacts (ms).
- **limiter threshold** = hard ceiling for sudden peaks.
- **speechLift / bassCut** = pre-EQ shaping so dialogue stays clear and bass booms/rumble
  travel less.

The three-band compressor treats bass (<200 Hz), mids (200 Hz–4 kHz, where dialogue lives)
and highs (>4 kHz) differently: bass is squeezed a bit harder with less makeup so explosions
are tamed without becoming boomy.

### Tuning to taste

Edit `app/src/main/java/com/example/evenvolume/VolumePreset.kt` and rebuild. Simple rules:

- Whole thing too quiet or too loud? Change **makeupDb** (about 2–3 dB steps is noticeable).
- Loud scenes still jump too much? Lower **thresholdDb** by 2–4 dB or raise **ratio** / lower
  **limiterThresholdDb** by 0.5–1 dB.
- Quiet dialogue still hard to follow? Raise **speechLiftDb** (1–3 dB is plenty) or
  **makeupDb**.
- Pumping or “breathing” sound? Raise **releaseMs** (e.g. from 330 to 450 ms) and/or
  **attackMs**.
- Too much hiss or background noise? Reduce **makeupDb**; the compressor raises the noise
  floor along with quiet dialogue.

Then run **Build → Build APK(s)** again and reinstall. Reinstalling from the same computer
keeps your saved On/Off and level settings.

---

## 6. Limitations, caveats and troubleshooting

**Android 9 (API 28) or newer is required for processing.** The app intentionally installs on
Android 8.x so it can tell the user why it cannot work there. The APK targets Android 15
(API 35).

**Dolby / DTS / bitstream passthrough bypasses EvenVolume.** When the TV sends bitstream
audio to a soundbar, receiver or optical output, the audio is decoded *outside* Android and
never passes through Android's mixer, where audio effects live. Symptoms: status says
“Active · All apps” but volume still jumps. Fix: TV **Settings → Sound → Digital Audio Out /
Audio format → PCM** (names vary: “PCM”, “Auto” vs “Pass through”, “Dolby Digital off”, “DTS
off”). Also turn off any “Dolby Atmos”/“Dolby Audio processing” mode that repackages audio.
After changing, restart playback (and if needed, close and reopen EvenVolume).

**Soundbar, AV receiver, HDMI ARC/eARC, optical.** Same PCM rule applies: the TV must decode
to PCM and send stereo PCM over HDMI/optical so the effect runs on the TV side. Many
soundbars and receivers also have their own “Night mode”, “DRC” or “Dialogue enhancer” that
can double up or conflict with EvenVolume — pick one, or test each. On Bluetooth speakers,
audio is normally PCM and can be processed, though a Bluetooth speaker's own DSP may still
react differently.

**TV's built-in tuner and HDMI-in sources.** Audio from the TV's own antenna/cable tuner,
SCART/HDMI-in devices or the TV's internal “TV speakers only” menu sounds may be handled by
the TV firmware's audio path and not pass through Android's mixer. EvenVolume is designed for
apps running *on* Android TV (streaming apps, YouTube, Kodi, Plex, IPTV apps, etc.). If you
use a set-top box plugged into an HDMI input, the effect generally cannot reach that input's
audio — enable a similar night/dialogue mode in the set-top box or AV receiver instead.

**Some apps bypass effects or never announce sessions.** On TVs where only per-app fallback is
allowed, only apps that broadcast `OPEN_AUDIO_EFFECT_CONTROL_SESSION` are processed. Apps
that never announce their sessions (some streaming/DRM players, some games, raw AudioTrack
players, bitstream players) will not be evened out in that mode. There is no permission-free
way around this; the app's screen tells you which mode is active so you are never misled.
Similarly, during DRM-protected playback some devices mute or bypass audio effects.

**Global mode on Android 9+ is officially deprecated.** Audio session 0 and global effects
still exist on most TVs and often work, but Google discourages them and some manufacturers
disable or ignore them. Per-app mode is the standards-compliant fallback. On some firmware
global attachment appears to succeed (`hasControl()` true) while the TV's audio HAL ignores
the effect — if nothing audibly changes and you have confirmed PCM output, the TV's firmware
is likely ignoring third-party effects.

**App killed after sleep or days of standby.** EvenVolume runs as a foreground service with an
ongoing notification and restarts after reboot (`BOOT_COMPLETED`) and after updates. Some TV
firmwares aggressively stop background apps when the TV sleeps; if the status notification
disappears, open EvenVolume once or look for a battery-optimization setting for EvenVolume
and disable it. Battery-powered devices restrict more; TVs generally do not.

**Notification permission denied on Android 13+.** The foreground service still runs and
processes audio; only the ongoing status notification is hidden. You can re-enable it in TV
Settings → Apps → EvenVolume → Notifications.

**Reboot when EvenVolume was switched Off.** If you turned the On/Off card to Off before
rebooting, EvenVolume stays Off after the reboot and does not start the service. Turn it On
once from the app and it will restart automatically on later boots.

**Installing an update fails with “App not installed” or a signature error.** The new APK was
signed with a different key. Uninstall EvenVolume first, then install the new APK (this
resets the saved On/Off and level).

**Permissions used (and nothing else):**

| Permission | Why |
|---|---|
| `MODIFY_AUDIO_SETTINGS` | Normal permission needed to attach the audio effect. Auto-granted. |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | Keep processing while other apps play (special-use foreground service type, with the required subtype property). |
| `RECEIVE_BOOT_COMPLETED` | Restart the service after a reboot. |
| `POST_NOTIFICATIONS` | Show the required ongoing foreground-service notification on Android 13+. |

There is **no `INTERNET`**, no `RECORD_AUDIO`, no microphone or camera code, no storage,
location or contacts permission, no ad library and no analytics. Settings (On/Off and level)
are stored only in the app's private SharedPreferences on the TV, and backups are disabled.

**Try it before relying on it:** play a loud action scene followed by quiet dialogue (and an
advert break, if your TV has ads) in each level, then verify the status pill and banner.
Sound processing is subjective and depends on your TV speakers, room and content; the numbers
in `VolumePreset.kt` are starting points meant to be adjusted.

---

## 7. Technical notes (for developers)

- **DSP construction** (`DspEngine.kt`): `DynamicsProcessing.Config.Builder(VARIANT_FAVOR_
  FREQUENCY_RESOLUTION, 2 channels, preEq=true with 6 bands, mbc=true with 3 bands,
  postEq=false with 0 bands, limiter=true)`, preferred frame duration 10 ms.
  - Pre-EQ bands: 100, 250, 1000, 4000, 8000, 20000 Hz with gains derived from `bassCutDb`
    and `speechLiftDb`.
  - 3-band compressor: band 0 cutoff 200 Hz (attack ×1.4, release ×1.15, ratio ×0.8,
    threshold −2 dB, makeup ×0.45); band 1 cutoff 4000 Hz (main settings); band 2 cutoff
    20000 Hz (attack ×0.6, release ×0.8, ratio ×0.9, threshold +1 dB, makeup ×0.8). Knee
    6 dB, noise gate −90 dB, expander ratio 1.0, pre-gain 0.
  - Limiter: linked on link group 0 across both channels, with per-preset attack/release,
    ratio 12–20 and threshold −1 to −2 dBFS, post-gain 0.
- **Global attach check** (`DspEngine.create`): construct → `channelCount > 0` →
  `hasControl()` → apply config → `setEnabled(enabled) == AudioEffect.SUCCESS`; on any
  failure the effect is released and `null` is returned so the service falls back.
- **Per-app receiver**: registered dynamically with `RECEIVER_EXPORTED` on API 33+ (needed
  because the broadcasts come from other apps) and the legacy two-argument
  `registerReceiver` on API 26–32. It parses `AudioEffect.EXTRA_AUDIO_SESSION` (int) and
  `AudioEffect.EXTRA_PACKAGE_NAME` (string), ignores invalid IDs (≤ 0) and its own package,
  de-duplicates repeated OPENs, releases effects on CLOSE, caps concurrent effects at 12
  (oldest evicted), and re-applies the current preset to every effect on level/On-Off
  changes.
- **Resilience**: a 15-second watchdog checks `hasControl()` on the global effect (re-attaches
  if lost) and audits per-app effects (re-creates or drops dead sessions).
  `OnControlStatusChangeListener` triggers recovery immediately. `AudioDeviceCallback`
  refreshes the output banner on route changes.
- **Service ↔ UI**: `MainActivity` binds to `VolumeService.LocalBinder`; the service is the
  single source of truth and persists changes via `Prefs`. `BootReceiver` handles
  `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.
- **Foreground service type**: `specialUse` with
  `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE`; on API 34+ started via the 3-argument
  `startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`.

### Verifying a build

```bash
./gradlew lintDebug assembleRelease
# permissions actually present in the APK:
aapt2 dump permissions app/build/outputs/apk/release/app-release.apk
# signature check:
apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
```

The release APK is built with `signingConfig = debug` on purpose so the project works out of
the box for personal sideloading. Replace it with your own release keystore before sharing
the app publicly or publishing it.

---

## 8. Device notes: Philips 7100 series (65PUT7129/98, Google TV / Android 14)

EvenVolume was tested on a **Philips 65PUT7129/98** — a 65" 4K LED Google TV from the 7100
series running **Android 14 (API 34)**. On that TV the app attaches to the **global output**
(session 0) and shows **Active · All apps**; the test unit reports a 32-bit `armeabi-v7a` ABI,
which is fine because EvenVolume contains no native code.

Hardware relevant to volume leveling on this model (from Philips' spec sheet):

| Feature | What it means for EvenVolume |
|---|---|
| Google TV on Android 14 | `DynamicsProcessing` is present. Expect **Active · All apps** (global mode); if a firmware version refuses session 0, EvenVolume falls back to per-app mode. |
| 2 × 8 W built-in speakers, Dolby Atmos, "Clear Sound" | The bundled **Medium** level is tuned for these speakers. Philips sound styles and Dolby virtualisation can colour the result — see the settings below. |
| HDMI 1 with **eARC**, two more HDMI inputs | A soundbar/receiver on HDMI 1 is the main passthrough risk: multichannel/bitstream output skips Android's mixer. |
| **Optical digital audio out** | Same passthrough risk as HDMI eARC. |
| 3.5 mm audio out, Bluetooth 5.1 | Analogue and Bluetooth audio are normally PCM and are processed by EvenVolume. |

### 8.1 Sound settings by audio route

Philips Android 14 menus (press **Home**, open the **Dashboard/gear** at the top right →
**Settings → Display & Sound**). Labels can differ slightly by firmware region.

| Audio route | Philips menu steps | What EvenVolume should show |
|---|---|---|
| **Built-in TV speakers** (simplest) | Settings → Display & Sound → **Audio output** → **TV speakers**. If volume still jumps on Dolby Atmos titles: Sound → **Sound style → Personal → Personal settings → Speaker virtualizer → Off**. | No amber output banner. **Active · All apps** is expected. |
| **Soundbar / AV receiver on HDMI 1 (eARC)** | Settings → Display & Sound → **Audio output** → **HDMI sound system** (eARC mode Automatic). Then **Audio output → Digital out format → Stereo (uncompressed)** — do **not** choose *Multichannel* or *Multichannel (bypass)*, which send Dolby/DTS bitstream that EvenVolume cannot touch. | Amber banner about **HDMI ARC** is expected and normal. If the soundbar has its own Night/Dialogue mode, use one system, not both. |
| **Soundbar / receiver via optical cable** | Settings → Display & Sound → **Audio output** → **Optical**. Then **Audio output → Digital out format → Stereo (uncompressed)**. | Amber banner about the digital output is expected. |
| **3.5 mm audio out, headphones, or Bluetooth** | Settings → Display & Sound → **Audio output** → choose headphones/analogue or pair Bluetooth. | Normally no digital warning. Audio is PCM and can be processed. |

The `Stereo (uncompressed)` recommendation also appears in Philips' own guidance for Netflix
Spatial Audio: stereo output plus **Speaker virtualizer → Off** gives the cleanest path for
EvenVolume to work.

### 8.2 Testing on a Philips Google TV

1. Install `dist/EvenVolume-1.0.1.apk`, open EvenVolume and leave it on **Medium**.
2. Play something in the TV's built-in **YouTube** or **Prime Video** app.
3. Check the top-right pill and the **HOW IT'S WORKING** card:
   - **Active · All apps** → global effect on session 0. Play a loud action scene, then quiet
     dialogue; if the jump is softened, you are done. Try **Night** for late viewing or
     **Light** for news.
   - **Active · Per-app** → the firmware refused the global effect; per-app mode lists apps
     as they start playback. Apps that do not announce an audio session are not covered.
   - **Not supported** → the firmware blocked third-party effects; the card explains why.
4. If the pill says **Active · All apps** but you hear no difference:
   - Confirm audio is set to **TV speakers** (temporarily switch **Audio output → TV speakers**)
     to rule out soundbar passthrough.
   - On TV speakers, set Sound style to **Personal** and **Speaker virtualizer → Off**.
   - With a soundbar/receiver, set **Digital out format → Stereo (uncompressed)** and restart
     the playing app.
   - The TV's **antenna/DVB-T2 tuner** and devices plugged into HDMI inputs may be handled by
     the TV's own audio path outside Android's mixer — EvenVolume targets apps running on
     Google TV itself.
5. **After standby or reboot:** EvenVolume is a foreground service and restarts after reboot
   when left On. If the status notification disappears, open EvenVolume once.

---

## 9. Licence

[MIT](LICENSE) — use it, modify it, share it.
