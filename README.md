# Praxis Companion (Android)

The phone side of [Praxis](https://github.com/ptachlasp/praxis), a task and project manager for Obsidian:

- **Reminders** as notifications, even when Obsidian is closed, with Done and Snooze.
- **Quick Task** on your home screen, for adding a task in plain words.
- **A list widget** that shows any Praxis query. It runs on the phone, so no computer is needed.

This is an early version. The list widget's way of running queries is new in 0.3.0.

## Install

You need Android 8 or later, and a vault on the phone with Praxis 0.9.3 or later turned on.

1. Download `praxis-companion-0.3.1.apk` from the [latest release](https://github.com/ptachlasp/praxis-companion/releases/latest) on your phone and open it. Android asks whether to allow apps from this source.
2. Open the app and choose your vault's folder.
3. For reminders, turn on *Reminders note for the phone app* in Obsidian, under Settings → Praxis → Tasks and dates.
4. For the widgets, press and hold your home screen and look for Praxis.

If you've renamed or moved the Praxis folder in Praxis's settings, set the same path in the app: the cog, then *Praxis folder*.

## Good to know

- **The app sees only what has synced to your phone.** Obsidian Sync runs there only while Obsidian is open, so open it now and then.
- **Lists refresh** about every 15 minutes, when you open the app, after you add or tick a task, and from the widget's refresh button.
- **New and ticked tasks reach your notes when Obsidian next runs** with Praxis, on any of your devices.
- **Reminders** come from a note that Praxis writes, covering the next 60 days.

## Privacy

The app has no internet permission, so it can't send anything anywhere. It reads the notes in the vault folder you choose, and keeps what the lists need in its own storage. It never edits your notes: it writes only its own files, in the Praxis folder.

## How it works inside

- **Reminders.** Praxis (0.8.7+) keeps `Praxis/reminders.md` in the vault (0.8.6 wrote `Praxis reminders.md`, which the app still reads if the new one isn't there) when *Reminders note for the phone app* is on: the next 60 days of reminders, the projects and the region settings, as a JSON block. The app reads it from the vault folder you choose (Android folder access), sets exact alarms, and shows a notification with Done, 10 min and Snooze… (every choice, and a day and time of your own); a tap opens the note in Obsidian (`obsidian://open`). It re-reads the note when opened, every 15 minutes (WorkManager), and after a restart, update or clock change. Reminders missed while the phone was off are shown if no more than 12 hours old.
- **Quick Task.** The + widget and the "New task" shortcut open `QuickAddActivity`, a WebView running Praxis's own code (`web/quickadd.ts`, bundled from the plugin's source by `web/build.sh`). Add writes `Praxis/inbox/task-<id>.md`; Praxis puts the task in that day's daily note with `^<id>`, and deletes the file. Its reminders are set on the phone at once.
- **Done** writes `Praxis/inbox/done-<id>.md` (by note, title and line, or by block id); a task still waiting in the inbox is ticked in its own file instead.
- **The app never edits notes.** Everything it writes is a file of its own in `Praxis/inbox/` or `Praxis/widgets/`.
- **List widgets (0.1.1).** "Praxis list" asks for a title and a Praxis query, and writes `Praxis/widgets/<id>.md` (frontmatter `praxis: widget`, `id`, `title`, and a ```praxis block). Praxis runs each query and puts the results in the reminders note under `widgets` (title, `asOf`, groups of rows with title, date, time, project, colour, note and line, `matched`, or `error`). The widget shows them in a scrolling list (`ListWidgetService`); ticking a row writes a done file and hides it until the next read; tapping opens the task's note. Removing the widget deletes its file.
- **Screens (0.1.1).** `MainActivity`: an app bar with settings, an "All set" line or a setup card, Today and Later with a time column, pull to read again, and a *New task* button. Quick Task (a bottom sheet in 0.1.1, a centred card since 0.1.2) has one row per detail in desktop Quick Task's order; Reminder opens a list of choices from `remindOptions` (plugin `src/nl/remindOptions.ts`), with *Something else…* for typed words. `Insets.pad` keeps content clear of the status bar, navigation bar and keyboard (Android 15 draws edge to edge).
- **0.1.2.** Quick Task is a card in the middle of the screen: the page sits in a frame that takes the keyboard's height (`Insets.pad(frame, keyboard = true)`, which then consumes the insets, since a WebView ignores its own padding), so the card stays in the middle of the space above the keyboard and scrolls inside when it's taller. The widgets use the Praxis identity (`w_lockup`, `w_mark`, `w_add`, `w_plus`, `w_ring`, `w_settings`) and their own colours `wBg`…`wMark3`: Praxis's colours in `values/` and `values-night/`, the phone's own colours (`@android:color/system_*`) in `values-v31/` and `values-night-v31/`, where the mark goes one tone. The list widget: the lockup with settings and + on top, then "Title · count" and the query in mono; projects as pills drawn by `Pill` (the name in the colour on a 12% tint with a 45% border, as `.praxis-project-pill`). While a changed query waits for Praxis (`ListQuery.pending`: the result's `query` isn't the saved one) it says "Updating…" and a tap opens Obsidian, whose opening on the phone is what syncs; `SyncWorker.followUp` reads the note every minute for 15 minutes after a change; a failed save says so.
- **0.2.0.** The soft layers look of Praxis 0.8.16 in Praxis's own colours, and Quick Task rebuilt on the plugin's own window. `PhoneQuickAdd` (`web/quickadd.ts`) extends the plugin's `QuickAddModal`, so a new field or word there comes with the next `web/build.sh`; `web/obsidian-stub.ts` stands in for Obsidian. Colours are in two places that must match: `res/values*/colors.xml` and the top of `web/quickadd.css`. Older notes above on pills and the parser no longer apply.
- **0.2.1.** The Praxis folder can be somewhere else in the vault, to match Praxis 0.9's *Settings → General → Praxis folder*: set the same path in the app under settings (the cog) → *Praxis folder*. Wherever these notes say `Praxis/`, read that folder. The page is Praxis 0.9's Quick Task.
- **0.3.0.** List widgets run on the phone. `Lists.run` lists the vault's notes with their dates and sizes (`VaultIndex`), has the new and changed ones boiled down to what Praxis needs (`digest`, kept in `notes-index.jsonl` in the app's storage), and runs the queries with Praxis's own code (`run`). Both functions are in `assets/lists.js`, bundled from `web/lists.ts` and `web/noteReader.ts` (which stands in for Obsidian's reading of a note), and run in Android's JavaScriptEngine (`ListEngine.kt`). If nothing has changed since the last run (`listStamp`), the engine isn't started. Praxis's settings, and the templates folders, are read from Obsidian's settings folder if the phone has them. Tasks waiting in the inbox are listed (rows with `inboxFile`), and ones ticked off there aren't. Lists run every 15 minutes, when the app opens, after Quick Task, a tick or a changed query, and from the widget's refresh button (`ListsWorker`). If a run fails, the widget uses the results Praxis put in the reminders note, as before 0.3.0; the notes above on "Updating…" and `followUp` are for that case only.
- **0.3.1.** The app's id is `com.ptachlasp.praxis.companion`, with a new signing key. Android treats it as a new app beside any earlier one.

## Code

- `core/` (pure, unit-tested): `RemindersNote` (reads the note), `Planner` (which alarms, what to show now), `InboxFiles`, `Moments`, `SnoozeChoices` (as the plugin's `task/snoozeChoices.ts`), `Contrast` (as `ui/contrast.ts`), `Extras` (projects and settings from the note).
- `Sync`, `Alarms`, `Notify`, `Store`, `Vault`, the receivers (alarm, actions, boot) and `SyncWorker`.
- `Lists`, `VaultIndex`, `ListEngine` (lists run on the phone, 0.3.0).
- `MainActivity` (home and set-up), `QuickAddActivity`, `QuickAddWidget`, `SnoozeActivity`, `ListWidget*`; `Palette.kt` has the project tints and the widgets' light and dark colours.

`lists.js` includes the [yaml](https://github.com/eemeli/yaml) library (licence in `web/yaml-licence.txt`).

## Building

```
web/build.sh /path/to/praxis          # Quick Task page and lists.js into app/src/main/assets
gradle testReleaseUnitTest lintRelease assembleRelease
PLAYWRIGHT_DIR=… CHROME=… node web/test-quickadd.cjs   # pictures in web/shots/
PRAXIS_SRC=… HARNESS=… node web/test-lists.cjs <vault>   # lists.js against the plugin (built), row for row; needs a simulated Obsidian that isn't published
gradle connectedDebugAndroidTest       # lists.js in Android's own engine; needs a phone or an emulator
```

`ScreensTest` runs the real screens and widget without a phone (Robolectric) and draws them to `app/build/screens/`. It downloads Android's own code from Maven Central on the first run; if that is refused, set the system property `robolectric.dependency.repo.url` to a mirror.

`local.properties` points at the Android SDK. The APK is signed with `app/sideload.keystore`, whose passwords are read from `app/signing.properties` (`storePassword`, `keyAlias`, `keyPassword`), so new versions install over old ones. Neither file is published: without them the build works but the APK is unsigned, and you sign it with a key of your own. Android 8 or later.
