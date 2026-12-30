# Review of PtR-Launcher `docs/pactorratt-changes.md`

Reviewed 2026-12-05 against `PactorRATT_Alpha` as it stands in this working tree, and against `PtR-Launcher` `docs/direction.md` and `docs/formats.md`. No code was changed.

The ten entries are the right work. Items 1 through 7 can be built once the questions below are written back into `pactorratt-changes.md`. Where that file and `direction.md` disagree, say which one wins. Line citations in the change list were rechecked and still land on the code they name, except the COM-port warning, which is `AppController.java` lines 2580–2584 rather than 2579.

Item 4 stays dropped. Nothing to build.

## Please update the launcher docs with this

Answers in `pactorratt-changes.md` are enough. If an answer changes `direction.md` or `formats.md`, update those too so a later edit does not revive the old rule.

1. The exact `build=` text for a regular build, a revision 0 build, an experimental build, and a run with no manifest attributes.
2. Whether experimental jars carry an id attribute, and what `PactorRATT.status` must contain so the splash accepts `ready`.
3. The property names in `build.number.properties`, and whether `tools/IncrementBuild.java` is deleted or left unused.
4. That `src/main/resources/build-info.properties` is filtered with the same build and revision the manifest gets. `BuildInfo` reads that resource before the manifest.
5. Lock timing: on the main thread, before `SwingUtilities.invokeLater`, and how an open failure that is not a held lock is different from exit code 10.
6. The duplicate-copy dialog text, since `javaw` has no console and the launcher also tells the user.
7. Status-file line endings, boolean spelling, and the rename retry. What PactorRATT does if the rename still fails.
8. Whether `waitingForUserInput` stays on from the end of the startup warning until the main window is about to be shown.
9. The exact startup-failure log path, overwrite or append, and whether a dialog is shown when the launcher is not the parent.
10. Which `settings.json` keys are prompted, which silently take the default, what counts as unreadable, and what exit code cancelling the prompt uses.
11. That a `settings.json` which cannot be parsed is not rewritten.
12. Gson, or no new dependency.
13. Debug-log retention count, the file pattern, and a sweep on every start even when debug logging is off.
14. Java 25 testing on the bundled runtime image, not only a full JDK 25.
15. The window-title change from `b105` to `115` / `115r1`, and that `direction.md` is updated so `ready` is no longer "idle or auto-connecting".

## Conflicts to settle first

`direction.md` still says `ready` means PactorRATT is idle or has started auto-connecting, and that this normally takes 5–10 seconds. `pactorratt-changes.md` item 5 says `ready` is set immediately after `main.setVisible(true)` and before `armListenOnStart()` and `connectTnc()`. Those are different moments. The later file is the one that keeps the splash off the COM-port warning and the compatibility dialogs. Update `direction.md` to the same moment, including the "started properly" sentence under First-launch check.

`direction.md` also says `waitingForUserInput` is only the missing-settings prompt. Item 5 now includes the startup warning and any other dialog before `ready`. Update that sentence too.

`formats.md` says a status file whose `build` names another build is ignored, as if the file were missing. Item 1 says experimental jars do not need `PactorRATT-Build` and `PactorRATT-Revision`. The splash waits for `ready` on every launch, including a build started from `Old\experimental\`. If that jar has no attributes, PactorRATT cannot write a `build` line that matches `build.json`'s `id`, the status file is ignored, and the splash stays up for 30 seconds on every experimental start. Either experimental jars get an attribute the program can read, or a status file is still honored for `ready` and `waitingForUserInput` when the build is experimental.

The "already does right" list says everything PactorRATT writes stays in `config\`. That is true of automatic writes today, apart from a transcript the user saves through a file chooser. `PactorRATT.lock` and `PactorRATT.status` are specified beside the jar, as siblings of `config\`. Narrow that bullet so a later change does not move the lock and the status file into `config\`.

## 1. Build and revision in the jar

Current display is the build number with a `b` prefix: `PactorRATT_Alpha b105`, `PtR FEC b105`, `PtR ARQ b105 — CALL`, and the startup line `Build: 105  <time>`. `AboutDialog` does not show a build number. Item 1 replaces that with `115r1`, or `115` when the revision is 0. Confirm the `b` prefix is going away, including on the FEC and ARQ titles, and say whether About should start showing it. One formatter should feed the titles, the startup line, and `PactorRATT.status`.

`BuildInfo` returns the first hit in `build-info.properties`, then the manifest. Maven filters `src/main/resources/build-info.properties`, which today is only:

```
buildNumber=${buildNumber}
buildTime=${buildTimestamp}
```

Putting the new attributes only in the two manifest lists is not enough. If the resource contains a build number, `BuildInfo` never reaches the manifest for that value, and a missing revision key there becomes "no revision". Add the revision to the filtered resource as well as to both manifest entry lists (the jar plugin and the shade transformer). The shaded jar is the one that runs.

An unpackaged run has neither source and today shows `b?`. Say what the titles and `PactorRATT.status` use in that case. A `build=?` line will not match `build.json`, so the splash will ignore `ready`. That is fine for an IDE launch. It is not fine for any jar the launcher starts.

Manifest values are plain decimals with no leading zeros, revision always present, `0` for a first release. The shown form used in the status file and the UI is `115` or `115r1`, never `115r0`, `b115`, or `115 r1`. Say that in the change entry so it cannot drift from `formats.md`.

## 2. Build numbers set on purpose

Agree. `tools/IncrementBuild.java` runs in Maven `initialize`, so `mvn test` and `mvn compile` burn a number. `buildAndPackage.ps1` skips that with `-Dexec.skip=true`, so every jar from that script repeats the number already in `build.number.properties`. A revision field removes the reason for the `b` / `c` jar-name suffixes.

Say the property names. Suggested, matching the file that already exists: `buildNumber` and `buildRevision`. An ordinary Maven run only reads them. The properties plugin already loads that file at `initialize`, which is early enough for resource filtering.

Say whether the increment plugin execution and `IncrementBuild.java` are removed. Leaving them in the build means the next person who runs Maven without `-Dexec.skip` still burns a number. `buildAndPackage.ps1` can drop `-Dexec.skip=true` once nothing in `initialize` writes the file.

No separate release command unless you want one. Hand-editing the two properties is enough for the first launcher build.

## 3. `PactorRATT.lock` and exit code 10

Agree with `RandomAccessFile` in `"rw"`, `getChannel().tryLock()`, and holding both until the process exits. Take the lock on the thread that called `main`, before `SwingUtilities.invokeLater`. Inside the `invokeLater` runnable is already too late: `main` returns, and a second process can pass the check before the first one runs on the EDT.

`javaw` has no console. "Say a copy is already running" has to be a dialog. The launcher also tells the user on exit code 10. Give the dialog title and body, or say the launcher's message is enough and PactorRATT should exit 10 with no window when it can tell the launcher started it. There is no such signal today. A dialog is the right default for a double-clicked jar.

Do not treat every failed open as a held lock. `formats.md` says the lock is held if the file cannot be opened or `tryLock()` returns null. A read-only folder, a full disk, or a path that is not a file also fails the open. Exit 10 tells the launcher the start was not a failure, so it will not roll back. Use exit 10 only when another holder has the lock (`tryLock()` returns null, or the open fails with a sharing violation). Any other I/O failure is a failed start: write the startup error from item 6 and exit 1.

Windows releases the lock when the process exits, including `System.exit` and a crash. A shutdown hook is optional. Do not open this file with `java.nio.file`.

## 5. `PactorRATT.status`

Agree with the file living next to the jar, the three keys, the temp-file rename, writing it on every start, and leaving it behind on exit. The launcher deletes it before the next launch.

Write, as far as this program is concerned:

```
build=115r1
ready=false
waitingForUserInput=true
```

UTF-8, no BOM. Say whether the line ending is LF or CRLF. The reader should accept either. Booleans are the lowercase words `true` and `false`. `build` is the shown form from item 1, with no quotes and no `b` prefix. Key order does not matter. Unknown keys may be added later. Rewrite the whole file when a flag changes.

The rename retry is specified for the launcher ("10 tries over about 10 seconds" in `direction.md`) and then pointed at with "like any other". PactorRATT has no rename helper. Copy the actual rule into this entry: which failures are retried, the delay, and the count. Also say what happens if the last try fails. Continuing without a status file makes a good build look frozen and invites a rollback. Exiting 1 rolls back a build whose only fault was a locked status file. Pick one.

There is a gap between the warning and the main window. Item 5 turns `waitingForUserInput` off when the warning closes, then builds `AppController` and `MainWindow`, then shows the window, then sets `ready`. The constructor does file work and builds the whole Swing UI, and it does not show a dialog. While that runs, the splash comes back over an empty screen. Say whether `waitingForUserInput` stays on until immediately before `setVisible`, so the splash stays away for that stretch.

`setVisible(true)` does not mean the window has painted. `connectTnc()` can open a modal dialog in the same EDT turn, and that dialog can cover the main window before the first paint. Setting `ready` before that call still lets the splash leave within about a quarter of a second, which meets the reason given in item 5. Say if you want one yield so the main window paints, then the `ready` write, then `armListenOnStart()` and `connectTnc()`.

Dialogs after `ready` are fine and should not touch the status file. That includes the COM-port warning (`AppController.java` 2580), the "TNC is already connected" notice just above it, startup-message dialogs, and the compatibility warning. `AppController`'s constructor shows none of these. `MainWindow`'s constructor does not either.

Cancelling the startup warning stays exit 0. The status file can still say `waitingForUserInput=true` when the process dies. The launcher treats a clean exit before `ready` as the user closing the program. Confirm that a leftover `waitingForUserInput=true` does not pause that decision.

## 6. Exit code 1 and a startup error file

Agree. An exception inside `invokeLater` today is printed and the process keeps running with no window.

Name the file. `config\startup-error.log` is a good choice: a failed-start copy already takes all of `config\`, and the debug log is off by default (`AppConfig.java` line 44). Say overwrite, not append, so the copied folder is this start. Include the build shown form and the stack trace. Write it even when debug logging is off.

If `config\` cannot be created, write the same file beside the jar. A `.log` file there is also copied. If both writes fail, still exit 1.

`System.exit(0)` for the cancelled warning does not throw, so a `catch (Throwable)` around the rest of startup will not turn a cancel into exit 1. Keep the cancel call outside that catch anyway.

Say whether the user gets a dialog. Under the launcher, the rollback message is what they see, and a dialog underneath it is easy to miss. Without the launcher, `javaw` shows nothing unless PactorRATT opens a dialog. A short dialog plus the log file covers the double-clicked jar.

This catch is startup only. Later EDT errors and the serial reader do not exit the process today, and a failure after `ready` is not a first-launch rollback. Leave that as it is unless you want it in scope.

## 7. Settings compatibility

The problem statement matches the code. `ConfigStore.save` rewrites `settings.json` from the fields it knows (`toJson`, line 230). Unknown keys are dropped. A missing key keeps the default inside `apply` (line 305) with no prompt. A missing file returns defaults and is not written until something else saves (lines 118–121). A file that does not parse as a flat object still does not throw. The parser returns whatever pairs it could see, `load` applies those, and the next save replaces the file.

Agree with the fresh-install proposal: no `settings.json` means take every default and do not ask. Asking there would prompt for every key. Write that as the rule, not as a proposal.

The prompt has to be specified key by key. "A missing setting" covers every field `toJson` writes. Several of those are window geometry and tree state. An older `settings.json` that lacks a key added last month would prompt on the first launch of the new build. Mark each key as **prompt** or **silent default**:

| Key | Default today | Note |
|---|---|---|
| `callsign` | empty | A present empty string is a real value. Do not prompt for blank. |
| `comPort` | empty | Same. Auto-connect already warns later if it is blank. |
| `baudRate` | 9600 | |
| `dataBits` | 8 | |
| `stopBits` | 1 | |
| `parity` | `NONE` | |
| `flowControl` | `NONE` | |
| `commitMode` | `LINE` | Enum name. |
| `listenOnStart` | true | |
| `autoConnectTnc` | true | |
| `debugLogEnabled` | false | |
| `Display Startup` | false | The stored name has a space. `displayStartup` is accepted on read and written back as `Display Startup`. |
| `onlyOneArqWindow` | false | |
| `closeFecOnArqLink` | false | |
| `suppressConnectFrames` | true | |
| `transcriptTimestamp` | 0 | |
| `sendAllOnCho` | true | |
| `cannedHandoverText` | `KKK` | |
| `cannedDisconnectText` | `SK` | |
| `cannedCqText` | empty | |
| `cannedCqFooter` | empty | |
| `awayMsg` | empty | |
| `wrapColumns` | 80 | |
| `outgoingText`, `incomingText` | gray, black | Color format is whatever `AppConfig.formatColor` writes. |
| `textSize` | 13 | Legal range 8–28. |
| `cqRepeat` | 1 | A stored 0 is clamped to 1. Say that clamp is not a prompt. |
| `buddiesExpanded`, `heardExpanded`, `mentionedExpanded` | true | UI state. |
| `windowMain`, `windowArq`, `windowFec` | empty | UI state. Empty means platform placement. |

Recommendation: prompt for nothing in the UI-state rows, and prompt for a missing key only where the default would change how the radio behaves. The table needs your marks either way. Also say whether one dialog lists every missing key or each key gets its own dialog. Reusing `ProgramSettingsDialog` is a poor fit. It edits the whole setup and does not know which keys were absent.

`direction.md` says a value that cannot be read is missing, and then the prompt runs. Item 7 does not repeat that. Define unreadable for the types above. Examples that are silent today: `commitMode` of `FAST` becomes `LINE`, `Boolean.parseBoolean("yes")` becomes false, a bad color becomes the default, `textSize` of `3` is parsed and may then be clamped. Say which of those prompt. JSON `null` should be missing. A present key whose value is the default must not prompt.

Cancelling the prompt needs an exit code. Exit 1 rolls the build back, which is a bad result for "not now". Exit 0 matches the startup warning and leaves the build unconfirmed. Say which, and say that Accept writes `settings.json` immediately, preserving unknown keys, so the next start does not ask again.

If the file cannot be parsed, do not replace it with a fresh document. Today the next save would. Say whether PactorRATT renames it aside, runs on defaults without saving, or exits 1. Unknown keys only survive a round trip when the original values are still in memory. The current parser stores a `Map<String, String>` and cannot keep a nested object or an array. Preserving "anything this build does not recognize" means keeping the original JSON values, not just strings.

The other files in `config\` do not yet follow the three rules in the proposal:

- `config.ini` ignores unknown sections and is created only when missing. That part already fits.
- `macros.ini` keeps the comment header and every `[section]`. A section this build does not treat specially is still a macro button. Say if that is "kept" enough.
- `buddies.json` is `CALLSIGN|Name|Note` lines, without the last part when there is no note. A build from before notes (0.0.120 and older) joins the note to the name, and saves it like that. An old JSON array is read once and rewritten as those lines, which drops anything that is not a callsign string.
- `heard.json` and `mentioned.json` are flat JSON arrays of strings. `saveMonitorList` rewrites them and drops any other content. The connect list is not a file.

Say whether those rewrites are in scope for the first launcher build, or whether "keep unrecognized content" applies to `settings.json` only until a later build.

Startup order that satisfies item 5 and item 7: take the lock, write status with `waitingForUserInput=true`, show the startup warning, run the missing-settings prompt if `settings.json` exists and a prompted key is absent or unreadable, show the main window, set `ready`, then listen-on-start and auto-connect. The warning already reads `callsign` for the tester line, so it stays before the prompt.

## 8. Strict JSON

The description of `escape` and `parseSimpleJsonObject` is right. Tabs and other controls are written raw. `\t` is read back as `t`. `\u00e9` is read back as the letters `u00e9`. A strict parser, which the launcher uses for `callsign`, rejects the whole file when any string contains a raw control character. The callsign itself can be fine and still be dropped.

Fix the reader and the writer in the same build as item 7. A reader that preserves unknown values and a writer that emits strict strings are one change. The new reader has to accept files the current writer already produced, including raw tabs, or the first launch of a copied `config\` still hides the callsign. The launcher reads `settings.json` after the process starts and does not wait for PactorRATT to save. Say whether startup rewrites `settings.json` when it loads a file that is not strict, so the check-in on a later launch sees a legal file. A rewrite on the first launch is too late for the check-in that is already in flight, and it is enough for every launch after that.

Gson is a suggestion in the change list, not a decision. It is not a dependency today. `ConfigStore` says it avoids a JSON library. Gson under Apache-2.0 can be shaded into this AGPL jar, and it keeps unknown keys if the file is loaded as a `JsonObject` and saved whole. A small hand writer that escapes controls, plus retaining the original parsed tree, does the same job without a dependency. Pick one in the doc.

Residual risk, already accepted for server builds: an old jar that reads a new file turns a written `\t` into `t`. Users can still point an old standalone jar at a `config\` the new build has saved. No change requested. Do not rename `Display Startup` while doing this. The launcher only reads `callsign`, and the spaced name is already on disk.

## 9. Debug log rotation

Agree. Each enabled launch creates `config\debug-<yyyyMMdd-HHmmss>.log` and nothing deletes the old ones, so they are copied into every new build and into `Old\`.

Lock the count. "Such as 10" should become 10, or another number you actually want. Delete only files matching `debug-*.log` in `config\`. Leave `startup-error.log` alone. Sweep on every start, including when debug logging is off. A user who turned it on once would otherwise keep those files for every later install. Keep the newest files by last-modified time, and do not delete the file just opened. Two starts in the same second share one name today. That is outside this item.

## 10. Run on Java 25

No code change is implied. The test command in the entry is a full JDK: `javaw -jar PactorRATT.jar` with no extra options. A full Oracle JDK 25 will not show a missing `jdk.localedata` or `jdk.charsets`. Those modules are dropped by `jpackage`'s default set, which `direction.md` already notes under Topics to specify next. Run this check with the runtime image the launcher actually ships: `runtime\bin\javaw.exe -jar PactorRATT.jar` from the build folder.

Current code only decodes with UTF-8, US-ASCII, and ISO-8859-1. All three are in `java.base`, so dropping `jdk.charsets` does not by itself break host-mode text. UI strings are Java strings painted by Swing. The useful locale check is a non-English Windows locale and a transcript that contains characters outside Latin-1, on that bundled image. `Enable-Native-Access: ALL-UNNAMED` is already on both manifest lists for jSerialComm.

Keep `--release 21`. The minimum-Java field the publishing tool asks for is not a `PactorRATT.jar` manifest attribute in `formats.md`. The jar table lists `Main-Class`, `PactorRATT-Build`, and `PactorRATT-Revision` only. Leave the "states 25" requirement on the channel manifest unless you add a jar attribute and name it here.

## What should stay

These still match the code and the launcher can keep relying on them:

- `callsign` is a top-level string. Since 0.0.123 it is the Pactor callsign, and the one for packet is `packetCallsign`. `AppConfig.setPactorCallsign` trims it and upper-cases it with `Locale.ROOT`.
- `resolvePortableRoot()` is the folder that contains the jar, or `user.dir` when the code source is not a jar. `config\` is under that folder.
- Cancelling the startup warning calls `System.exit(0)`.
- The main window's close button and Exit menu call `attemptExit`, which ends in `System.exit(0)`. If an ARQ link is up, a modal Abort / Disconnect / Cancel dialog runs first. The process, and so the lock, stays alive until that dialog finishes. An update that is waiting for the lock will wait through it.
- `TncInitializer.enterHostMode` probes for host mode before it sends `HOST ON`.
- Both manifest lists carry `Enable-Native-Access: ALL-UNNAMED`.
- A failed TNC connect shows a dialog and leaves the process running (`AppController.java` around 2728–2736). The text is `result.message` when there is one, and `TNC connection failed.` when there is not. Two copies from different folders can still run. The same folder is what item 3 stops.
- There is no update check and no self-restart.
