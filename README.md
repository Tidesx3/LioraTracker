# Liora

A workout tracker that is fast to log with, owned by its user, and built to grow into an ecosystem:
an offline-first Android app that syncs to your own Google Drive and to a server of your own at home, where
AI agents can work with your training.

**Status:** Phases 1 (the offline MVP) and 2 (design and motion) are done: the app has its look, a vivid
violet with the Sora typeface, floating cards and pills, small drawn scenes on empty screens, and a
voice of its own in English and German. It wears Liquid Glass: the tabs, the workout bar and the
rest timer float as glass that bends what scrolls beneath them, over soft glows of violet (the solid look is
a switch away in Settings). Logging moves: a ticked set's check pops and its row fills, the totals and the rest
countdown roll like an odometer, haptics mark sets and records, and a record bursts into confetti.
Cards grow into the screens they open, back follows the finger, and the logger rises from the workout
bar. The database, domain logic, exercise library with
custom exercises, German, the foldable layouts, routines with folders and supersets, and the logger
(number pad, rest timer, live workout notification, personal records, tabletop mode) are done. History
is done too: list, calendar, workout detail (repeat, save as routine, delete) and editing past workouts
in the logger, times included. Each exercise's page charts its progress (e1RM, weight, volume, reps),
lists its records and sessions, and flags a stall. The Progress tab shows the weekly streak, a
consistency grid, sets per muscle on a body heatmap, every exercise's best, and a monthly report.
Body tracks bodyweight, body fat and circumferences day by day, with a chart and the change over the
month, and keeps progress photos private on the phone, compared side by side with the weight change
between them. Settings cover rest defaults, an RPE column in the logger, units (kg or lb, km or miles, cm
or inches, shown and typed everywhere), the e1RM formula, the stall window, theme and language. Gyms
describe their bars, plates, dumbbells and machine stacks: the logger's ± steps go to weights the gym
can load, show the plates per side for a barbell, and add warm-up sets. Everything backs up into one
file (readable JSON plus the photos) that restores on another phone without overwriting newer changes,
and workouts and body measurements export as CSV for spreadsheets, apart or in one file. Workouts and body measurements import from Hevy and Strong
exports, with a review of which exercise each name becomes; gym-specific machines become variations of
their own. Phase 3 is done: everything syncs through a hidden folder in your own Google Drive (Settings
› Your data), in the background or by pulling the Train tab down, deletions and photos included, with what's still
waiting and the space it takes in view. Copies from earlier days are kept there too (the last 7 days, 4 weeks and 12 months), and going
back to one shows what it would change first and can be undone. Liora also syncs with a server of your own at home
(see [Your own server](#your-own-server)), next to Drive or instead of it, and AI agents such as Claude Code can read
and change your training there: a weekly review, a new routine, with every change undoable. The server brings Liora to
the browser as well, to look at your training and to edit it. With that Phase 5 is built; trying it out at home is next.
Health Connect gets every finished workout and brings in weight and body fat from apps like Samsung Health. On the first start, a short walkthrough shows how Liora works, asks kilograms or pounds,
and offers sync. With Phase 4, a routine's exercises can use double progression, so the next workout
starts a step heavier once the sets reach the top of their rep ranges, and says why (Settings › Progression
tunes how). The logger marks each set that reaches the top of its range and celebrates the step the moment
it's earned, and the summary lists the steps up, along with exercises without progression that are ready for
more weight. Every workout races the last one: each set done shows whether it beat last time's, and a
scoreboard keeps count, on the summary too (Settings › Workout turns it off). A weekly goal of training days
heads the Train tab, a ring filling as the week goes; the streak counts weeks that reach it, and every six of
them earn a rest week, so a week off now and then doesn't end it. A folder of routines can be a rotation, and the Train tab says which one is next, as does a
home-screen widget, which follows the workout while it runs. On Android 16 the workout is a Live Update: the
set and the rest in the status bar and on the lock screen. And the release app updates itself from this repo's
GitHub Releases, saying what's new first. Phase 4 is done. Any AI can write routines for Liora: a program in a
rotation, supersets, progression, exercises of your own, as a file Liora imports after showing what's in it
(see [Routines from an AI](#routines-from-an-ai)). Details and progress are in [docs/PLAN.md](docs/PLAN.md).

## Principles

- **Logging speed first.** One tap per set, previous values inline, and a rest timer that starts itself.
- **Your data.** No paywalls or limits, full export at any time, local-first, and sync to storage you control.
- **Never lose a workout.** The active session is persisted on every change.
- **Clean foundations.** Kotlin Multiplatform modules that the Android app and the server share.
- **Made for foldables too.** Adaptive layouts for phones and foldables such as the Galaxy Z Fold 7: two panes on the inner screen, and a tabletop logger.

## Stack

Kotlin Multiplatform · Compose Multiplatform (Android) · Navigation 3 · Koin ·
Room KMP · kotlinx.coroutines/serialization · Gradle convention plugins · Spotless/ktlint · detekt ·
Robolectric + Roborazzi.

## Getting started

Requirements: JDK 21 and the Android SDK (platform 37), which Android Studio provides, and
[Node](https://nodejs.org) 22.12 or newer for the server and its web app.

```sh
./gradlew :app:android:installDebug           # build and install on a connected device/emulator
./gradlew check                               # tests, formatting, detekt, lint
./gradlew spotlessApply                       # format
./gradlew :app:android:recordRoborazziDebug   # refresh UI screenshots in app/android/src/test/screenshots
```

### Release builds

Debug builds are much slower than what you'd ship: the code isn't optimized or precompiled. Judge speed on a
release build. It installs as its own app (`app.liora`, debug is `app.liora.debug`) with its own data; move
workouts over with Settings › Back up and Restore.

Release builds are signed with the key named in `keystore.properties` at the repo root (gitignored). Without
that file they come out unsigned and won't install. To set one up:

```sh
keytool -genkeypair -keystore ~/.liora/liora-release.jks -alias liora -keyalg RSA -keysize 4096 -validity 10000
```

```properties
storeFile=C:/Users/you/.liora/liora-release.jks
storePassword=...
keyAlias=liora
keyPassword=...
```

Keep a copy of both files somewhere safe: a release build can only be updated with the key it was signed with.

```sh
./gradlew :app:android:installRelease
```

### Publishing a release

Releases are built and signed on this machine and published on GitHub, where the release app looks for
updates once a day (Settings › About Liora). Set the version in `version.properties`, write what's new in
`docs/releases/<version>.md` (an `## English` and a `## Deutsch` section; the app shows the one in its
language), commit and push, then:

```sh
node tools/release/release.mjs --dry-run   # builds and checks it, publishes nothing
node tools/release/release.mjs             # tags v<version> and publishes liora-<version>.apk
```

It runs `check`, makes sure the APK is `app.liora` at that version and signed with the release key, then
tags and publishes with `gh`. Only the release build updates itself; debug builds never look.

### Measuring speed

Speed is measured on the phone, on a release build, by the macrobenchmarks in `benchmark/`. They run against a
benchmark build (`app.liora.benchmark`, signed with the debug key) that installs beside the real app with a year
of made-up training: a push/pull/legs rotation, two weeks at a holiday gym, and weigh-ins. The first run restores
it, which takes a minute, so measuring never touches your own data. Connect the phone over adb and unlock it:

```sh
./gradlew :app:android:generateBaselineProfile             # collects the baseline profile; commit what it writes
./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest  # startup and frames, about 20 minutes
node tools/benchmark/results.mjs                           # the table; --save <name> keeps it, --compare <name> puts one beside it
```

- **Startup** (`StartupBenchmark`): a cold start until the Train tab shows the week and the routines, with no
  code compiled ahead (as right after an install) and with the baseline profile (as the release build runs).
- **Frames** (`FrameBenchmark`): scrolling each tab, switching tabs, opening a workout and an exercise's progress,
  and ticking off sets, each with Liquid Glass on and off.
- **The baseline profile** (`BaselineProfileGenerator`) is the code those journeys run, compiled when Liora is
  installed instead of interpreted the first times. Release builds ship the one committed under
  `app/android/src/release/generated/`; collect it again when screens change a lot.

One class at a time: add `-Pandroid.testInstrumentationRunnerArguments.class=app.liora.benchmark.StartupBenchmark`.
Compare runs on the same screen (folded or unfolded), and saved runs are in `benchmark/results/`.

## Your own server

Liora has a server for a computer at home: one Docker container that keeps all your training and photos, backs
everything up every night (the last 7 days, 4 weeks and 12 months), and keeps your phones in step. Its page shows a
QR code, and the phone connects by scanning it (Settings › Sync › Your server). No account, and nothing goes to
anyone else. [docs/server.md](docs/server.md) shows how to set it up.

It brings Liora to the browser too: your week, history, progress, exercises and body on a big screen or a phone, in
English and German, light and dark. You can edit there too: routines, past workouts, exercises, measurements and
photos, each change with an undo. How it's built is in [web/README.md](web/README.md).

AI agents connect to it over MCP (Claude Code, Hermes and others), and can do everything you can: look back on your
week, make and change routines, correct workouts. You choose whether one may only read; every change is listed on the
server's page and can be undone, and a copy of everything is made before the first. Scripts get the same as a REST API.

```sh
./gradlew :server:run --args=reset-password   # any of its commands; without --args it starts the server, in server/data
./gradlew :server:installDist                 # what goes into the Docker image
./gradlew :server:preview                     # the web app with made-up training, at http://localhost:5480
```

## Routines from an AI

Ask any AI for a routine, and Liora imports it: Train › the import button, Settings › Your data › Import
routines, or share the AI's answer (or open its file) with Liora. The file format is public and made for AIs to
write: [docs/routine-format.md](docs/routine-format.md). Everything the routine editor does fits in it, along with
new exercises and variations of your own.

For AI agents on a computer, [tools/routine](tools/routine/README.md) searches Liora's exercise catalog, checks a
file exactly as Liora will read it, and reads a Liora backup so plans fit your numbers. It's a command line and an
MCP server, so it works with Claude Code, Codex, Gemini CLI, Cursor, Claude Desktop and others. Claude Code also
has a skill for it in this repository: `/liora-routine 3-day full body`. In an AI chat on the phone, the import
screen copies the format for you to paste into the chat.

## Layout

```
app/android        Android application: shell, navigation host, DI wiring
benchmark          Speed on the phone: startup and frame benchmarks, and the baseline profile's journeys
core/model         Pure domain types (KMP, also for the server)
core/common        Ids (UUIDv7), shared utilities
core/domain        Calculators and business rules (PRs, e1RM, volume, imports)
core/database      Room KMP database
core/data          Repositories (offline-first)
core/navigation    Route keys + tab-aware navigator
core/designsystem  Theme, icons, shared components
core/ui            Composables that know the domain: units, labels, records, the update card
feature/*          One module per app area: train, logger, history, exercises, progress, body, settings
sync/gdrive        Sync through the user's Google Drive
sync/server        Sync with the user's own server: the protocol, and the phone's side of it
server             The home server: the store, its own Liora, agents (MCP and REST), its pages, backups, Docker image
web                The web app the server carries (TypeScript, React)
integration/*      Health Connect, and Liora's releases on GitHub
tools/             Exercise catalog, icons, rest sounds, publishing releases, benchmark results, and the routine
                   tool for AIs
build-logic        Gradle convention plugins (liora.kmp.library, liora.cmp.feature, ...)
```

## Roadmap

0. Scaffold, design system, app shell ✅
1. Offline MVP: exercise library with unlimited custom exercises, routines, the active logger with
   rest timer and a live workout notification (next set, rest countdown, lock-screen actions),
   history, progress charts and PRs, body metrics and photos, JSON/CSV export, Hevy/Strong import,
   and English + German
2. Design and motion polish: more character, a bit quirky and playful, with animations that make
   logging feel good
3. Google Drive (appDataFolder) sync and Health Connect
4. Double progression, rotations, a home-screen widget, the workout on the lock screen, and updates from
   GitHub
5. A server at home (Docker) that the phone syncs with next to Google Drive, open to AI agents over MCP, with a
   web app and dated backups. Built and released as 0.5.0; next is trying it out at home
6. AI inside Liora, to be decided after the web app
