# To do

Bugs and polish that don't belong to a milestone yet. The roadmap lives in README.md.

The device checks for everything up to 0.4.10 were done on the phone and pass (2026-10-19); their lists are in
this file's history.

## Bugs and polish

- **Checks for routine notes and the rep range** (added 2026-12-23). Tests cover them, also between devices on
  different versions, and updating from 0.5.0 was tried on an Android 17 emulator. These need the phone:
  - After updating, each routine starts with the note its exercise had: take it out where it doesn't belong.
  - The range under the reps is readable at arm's length, on both screens.

- **Checks for the home server (Phase 5c)** (added 2026-12-22). Tests cover the server, syncing over HTTP and the
  phone's screens; typing the code, syncing, a server that's off and being disconnected were tried on an Android 17
  emulator against a real server. These need the phone and the VM:
  - The image: set it up docs/server.md's way on the VM. (The "Server image" workflow is green on both machines, and
    the image can be downloaded without signing in, 2026-12-23.)
  - On the phone: scan the code (the first scan may have to wait for Google's scanner), allow the home network,
    and see workouts and photos arrive on the server's page.
  - Away from home, Drive still syncs and Settings doesn't raise an alarm; back home the server catches up by itself.
  - Over Tailscale with `tailscale serve`: does Android 17 want the local network permission for it? If it does, the
    page should offer Allow there too (`HomeAddress.isAtHome`).
  - A backup from the server restores on the phone.

- **Checks for the web app (Phases 5e and 5f)** (added 2026-12-23). Tests cover its answers and signing in, and every page was
  looked at in Edge with made-up training; the installed server was also set up from scratch and signed in to, but
  without Docker. These need the server at home:
  - The numbers match the phone's: this week, the streak, a workout's records, an exercise's best, bodyweight.
  - Progress photos show up in Body once they've synced.
  - Editing (5f): a routine changed in the browser is on the phone after opening Liora, and one added there too; undoing
    it takes it back on the phone. Dragging works with a finger, and a photo from the phone's camera can be added.
  - It looks right in Chrome on the Fold, both screens, and in Firefox and Safari if they're ever used.

- **Checks for agents (Phase 5d)** (added 2026-12-23). Tests cover every tool, both generations of MCP, undoing and the
  pages, and the real Claude Code connected to a server with made-up data. These need the server set up at home:
  - Claude Code: "give me a weekly review" and "make me a push day"; the routine is on the phone after opening Liora.
  - Hermes connects with what the page shows, and answers the same.
  - A change made on the phone and one an agent made at about the same time both arrive; undoing the agent's on the
    page takes it back on the phone too.

- **Device checks for the dated copies (Phase 5b)** (added 2026-12-22). Tests cover all of it against a Drive in
  memory; these need the real one:
  - After a sync, Settings › Sync › Earlier copies lists today's. Delete a routine, go back to that copy, and the
    routine is there again; Undo takes it away again.
  - The next day, after a workout, there's a second copy.
  - Offline, the list says Drive can't be reached, and undoing still works.
  - The sheet's rim light sits on the sheet, also while dragging it and swiping back.

- **Device checks for the quality pass** (added 2026-12-21). Tests cover the logic, and the emulator showed the
  screen staying on in a workout and the keyboard on a new routine's name; these need the phone:
  - The screen stays on through a long rest with the logger open (Settings › Workout › Keep the screen on, off,
    lets it sleep).
  - The walkthrough's "Restore a Liora backup" through the real file picker, from Downloads and from Drive.
  - The picker's Muscle and Equipment sheets with the keyboard open, folded and unfolded.

- **Benchmarks: the first run on the phone** (added 2026-10-19). Everything builds and the made-up training
  restores in tests, but nothing has run on the Fold yet (README › Measuring speed):
  - `./gradlew :app:android:generateBaselineProfile`, folded, then commit `app/android/src/release/generated/`.
  - `./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest`, then
    `node tools/benchmark/results.mjs --save 0.4.10-cover`, and commit `benchmark/results/`.
  - Check that `assets/dexopt/baseline.prof` is in the next release APK, and see what the numbers say about
    startup's two blocking reads in `MainActivity` and about Liquid Glass's cost.

- **Strong exports from a German phone are untested.** The parser reads Strong's English column names in
  both layouts, with decimal commas. If Strong localizes its headers, the file is reported as "not from Hevy
  or Strong"; a sample would tell which names to add (`StrongCsv`).
- **`LoggerFlowTest.poundsAndTheRpeColumn` failed once** (2026-12-22, in a full `check`): RPE 8.5 was logged as 8,
  so the last key of the pad didn't count. It passed in the runs before and in six after. The logger writes in the
  order of the keys, so it's likelier a tap the test missed than a lost digit; if it comes back, look at the pad
  still moving when the test taps it.
- **Robolectric: a text field in a dialog never lets Compose go idle.** Find the cause, so the rename
  and save-as-routine dialogs can get UI tests. Narrowed down on 2026-10-08:
  - It isn't idling that's stuck but a layout loop: with the logger's rename dialog open, every
    Choreographer frame runs another traversal of the dialog window (`DecorView.onMeasure` → the
    AlertDialog's content), so Espresso's drain of the main looper never ends.
  - An AlertDialog with an OutlinedTextField on its own goes idle, also in an edge-to-edge activity with
    `adjustResize`. So something on Liora's screens behind it sets it off; next suspects are the logger's
    keyboard and number pad handling (insets, focus) and the duration that ticks every second.
