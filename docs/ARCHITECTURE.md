# PactorRATT_Alpha — Software Architecture

In-repo copy of the Cursor architecture plan. Normative product rules also live in [PtRa_specification.md](../PtRa_specification.md) §4.1. Portable I/O is **`{jarDir}/config/`** only (this file §3).

## 1. Product summary

**PactorRATT_Alpha** is a portable, single-process desktop chat program that links two amateur stations through one **PK-232 with Pactor firmware** using **Host Mode** over a user-selected serial port.

- The TNC owns the ARQ session; this app is a structured Host Mode terminal with a late-90s **AIM 3.x**-inspired UI.
- Display name: **PactorRATT_Alpha** (short form if needed: `PtR_Alpha`).
- **License:** AGPL-3.0 (replace current LICENSE text when implementing).
- **Stack:** Java **21**, **Swing**, **jSerialComm**, **Maven** uberjar.
- **OS:** Windows 10+, macOS, Linux (portable folder next to the jar).
- **Contact for compat popups:** `KJ7RBS@gmail.com`

### Explicit non-goals

File transfer, multi-user, store-and-forward, BBS, Winlink, encryption, logging to an online service (a logging program on the same PC is allowed), mobile apps, non-PK-232 TNCs, EAS/per-char confirm coloring, grey→green / TX-empty confirm coloring, Morse-ID disconnect (`CTRL-F`), auto-`AAB`, Spring/DI frameworks, generic TNC abstraction layers.

---

## 2. System context

```mermaid
flowchart TB
  subgraph stationA [Station A]
    UI_A[PactorRATT_Alpha Swing UI]
    HM_A[hostmode + serial]
    TNC_A[PK-232 Host Mode]
    UI_A --> HM_A --> TNC_A
  end
  subgraph stationB [Station B]
    TNC_B[PK-232 Host Mode]
    HM_B[hostmode + serial]
    UI_B[PactorRATT_Alpha Swing UI]
    TNC_B --> HM_B --> UI_B
  end
  TNC_A <-->|Pactor ARQ or unproto/listen| TNC_B
```

One active air session per station: **Idle (`Pt` standby)** | **Listen (`PTList`)** | **FEC UI / Unproto (`PTSend`)** | **ARQ (`PTConn`)**.

---

## 3. Process and package layout

One JVM process. Layered packages (no Spring):

| Package | Responsibility |
|---|---|
| `app` | Lifecycle, mode coordinator, window orchestration |
| `ui` | Main / Listen / ARQ windows, dialogs, status bar (EDT only) |
| `hostmode` | Frame codec, command send, event demux, init/compat, outbound drain |
| `serial` | jSerialComm port open/read/write (used only by `hostmode`) |
| `config` | `{jarDir}/config/` — settings, buddies, favorite frequencies, heard/mentioned, `config.ini` |
| `radio` | Dial frequency parsing, display, and ham bands. No I/O and no link to the TNC |
| `logging` | Logging program choice, one contact, and the DXKeeper message and sender. No link to the TNC |
| `util` | Per-launch debug log under `{jarDir}/config/` (when enabled) |

**Threading**

- Serial reader thread: bytes → Host frame parser → events.
- `hostmode` may use a small worker for command round-trips / timeouts.
- UI updates only via `SwingUtilities.invokeLater`.
- Never call Swing from the serial thread.

**Portable I/O (locked)**

`PactorRattAlphaApp.resolvePortableRoot()` is the folder that **contains the running jar**. IDE / class-folder fallback is `user.dir`. **All program files** are read and written under `{portableRoot}/config/`, except `PactorRATT.lock` and `PactorRATT.status`, which the launcher looks for beside the jar. There is no `logs/` directory, no top-level `buddies.json`, no temp-dir state, and no writes into the GitHub source tree unless that is where the jar actually sits.

Copying the jar (typical testbed: Downloads, or `Builds/`) creates `config/` **beside that copy**, not beside `user.dir` if cwd differs.

```text
{jarDir}/                              portable root (folder containing the running jar)
  PactorRATT_Alpha.jar                 Maven shade uberjar
  PactorRATT.lock                      held while this copy runs; a second copy from the folder exits 10
  PactorRATT.status                    build / ready / waitingForUserInput, read by the launcher
  config/                              created on demand; all program I/O
    settings.json                      COM, callsign, listen-on-start, FEC, OPPOLL, canned text, debug toggle;
                                       strict JSON via Gson; settings this build doesn't know are kept
    settings.bad.json                  an unparseable settings.json, set aside at startup
    startup-error.log                  the last failed start (exit 1): build and stack trace
    buddies.json                       CRLF JSON array; defaults N0CALL, KJ7RBS if missing
    frequencies.txt                    favorite frequencies, kHz|Name lines; created when one is added
    heard.json                         Listen inbound; cap 12; most recent first
    mentioned.json                     Listen inbound; cap 12; most recent first
    config.ini                         Host-command groups; [INIT] after coded init (hand-edit)
    debug-YYYYMMDD-HHMMSS.log          optional; one file per launch when Program debug log is on; newest 10 kept
  docs/                                optional in a release zip; not written by the app
```

**Not here:** Save-chat uses a user-chosen path. `<C>onnect` is session-only (no file). `version.properties` lives in the source/build tree, not in `config/`.

---

## 4. Application modes and windows

```mermaid
stateDiagram-v2
  direction LR
  [*] --> Idle
  Idle --> Listen: Listen_on
  Listen --> Idle: Listen_off
  Listen --> Unproto: FEC_Send
  Unproto --> Listen: TX_clear_return
  Idle --> ARQ: Connect_or_incoming
  Listen --> ARQ: Incoming_ARQ
  ARQ --> Idle: Link_end_no_Listen
  ARQ --> Listen: Link_end_Listen_on
```

| App mode | TNC posture | UI |
|---|---|---|
| Idle | `Pt` Pactor standby | Main only; inbound ARQ possible; no monitor |
| Listen | `PN` / `PTList` | Listen window created; destroyed on Listen off |
| Unproto (UI label **FEC**) | `PD` / `PTSend` | Same Listen window sending; simplex â€” no inbound ARQ |
| ARQ | `PG` / `PTConn` linked | One active ARQ window; Listen window idle/disabled |

**Window rules**

- At most **one active ARQ** link; many **dead** ARQ windows until user closes them (Save/copy OK; compose disabled).
- Incoming ARQ while Listen: open ARQ window; stop piping to Listen; disable Listen compose; after link ends, re-enable Listen pipe if Listen still on.
- Close active ARQ or Main while ARQ active â†’ dialog: Abort / Disconnect / Cancel.
- Main close with no ARQ â†’ close other windows and exit.
- New Connect allowed if no active ARQ (dead windows OK).

### Main window (AIM-like)

- Menu: File (Exit), Settings (COM / Program / TNC stub), Help (About).
- Collapsible sections (persist expand state): **Buddies**, **Heard** (whole-word `de CALL`), **Mentioned** (bare CALL), **`<C>onnect`** (session-only connect frames).
- Callsign field + **Connect**; **Listen** toggle; **LP:** + checkbox; mode label; TNC-connected indicator + **mycall:** from Host `ML` query.
- **Frequency row** (`FrequencyRow`): dial frequency, band, favorites. Never disabled with the TNC. Operator changes go through `AppController.setFrequency`, which is where CAT control will send from.

### Connection window (Listen or ARQ)

- Combined **transcript** (colors below).
- **App TX buffer** (IRS hold; not freely editable; right-click Edit).
- **Compose** + **Send**.
- Control buttons (ARQ set below, including **Flush ISS**).
- **Status bar:** ISS/IRS, TX on/off, FEC/ARQ/IDLE, link speed, link quality, retries, connected callsign, ticker of last N packet-type reports from TNC. Packet-type events: UBIT 10 ON → unsolicited `SOH $50 n ETB` (*w* change; hardware-proven on Pactor). ISS/IRS/speed still from polled `OP`. Ticker UI still stubbed.

**Log QSO** (`ConnectionWindow.logQso`): opens the window belonging to the program chosen in Program settings. DXKeeper's is `DxKeeperLogWindow`. Another program gets a `LoggingProgram` entry and a window of its own. The window is not owned by the ARQ window, so it survives that window closing.

**Transcript colors:** grey = local outbound (stays grey); black = remote / other.

**Link loss:** status + non-modal notice; compose read-only (copy/select-all OK).

---

## 5. Outbound text pipeline

```mermaid
flowchart LR
  Compose --> Commit
  Commit -->|IRS| AppTxBuffer
  Commit -->|ISS| FlushToTnc
  AppTxBuffer -->|become_ISS| FlushToTnc
  FlushToTnc --> TranscriptGrey
```

- **ARQ:** Line/Message commit. IRS → App TX. ISS → Host ch0 + grey transcript. **Flush ISS** / OPMODE IRS→ISS drain App TX.
- **Listen:** same commit setting. **Send** → App TX; **FEC / End TX** unchanged; **CQ** = canned CQ × repeat via the same FEC path (not App TX).
- **EAS:** off for Alpha (no per-char coloring, no grey→green).
- **App TX Edit:** flush compose→buffer, then buffer→compose.

Naming: always **App TX buffer** vs **TNC TX buffer**.

---

## 6. Host Mode I/O design

Reference: [`docs/PK232_HostMode_Reference.md`](docs/PK232_HostMode_Reference.md).

- Framing: `SOH CTL payload ETB` with `DLE` escape for `SOH`/`DLE`/`ETB`.
- **Command pacing (Ch. 4 §4.3):** The PK-232 always issues a response to each command; the host **must wait** for that response before issuing another command. Use `sendCommand` (not fire-and-forget) on product/init paths.
- **Data pacing (Ch. 4 §4.4):** After each Host data block (`CTL 0x2x`), wait for data-ack `0x5F … 00` before the next data block. `HostSession` serializes **all** command and data round-trips on one `hostIoLock` so concurrent ISS/ARQ/FEC callers cannot steal acks or clear each other's waiter queues; late responses are discarded on timeout before unlock.
- **`HPOLL OFF`:** continuous serial read; PK-232 pushes blocks; no periodic `GG` flood. Keep `GG` for Host entry probe / recovery only.
- Channel **0** for Pactor.
- **Max Host→TNC block size (Ch. 4 §4.8): 330 payload characters** excluding SOH/CTL/DLE/ETB — enforced by chunking inside `HostSession.sendData`.
- Demux by CTL: data `0x3x`, monitor `0x3F`, echo `0x2F`, link status `0x4x`, link msg `0x5x`, status/error `0x5F`, command rsp `0x4F`.
- **Mnemonics are case-sensitive** (see HostCommands header).

### Suggested `hostmode` types (sketch)

- `HostFrameCodec` â€” encode/decode blocks
- `HostSession` â€” port lifecycle, reader loop, send command/data with timeouts
- `PactorController` â€” mode changes, connect/listen/unproto, control actions
- `CompatChecker` â€” read `$0006..$0009`, apply fingerprint policy
- `HostEvent` â€” typed events to `app`/`ui`

---

## 7. Control map (UI â†’ TNC)

| UI action | Host / data action |
|---|---|
| Set callsign | `ML` (`MYCALL`) **and** `Mf` (`MYPTCALL`) from one config value |
| Listen on/off | `PN` / return to `Pt` |
| Connect | `PG` + callsign (`LP:` prefixes `!` unless already present; `!CALL` still allowed manually) |
| FEC send (UI) | `PD` (`PTSend`); end with `<CTRL-D>` (RECEIVE char) |
| Handover | Append `PTOver` char (`PV`, default `<CTRL-Z>`) |
| Handover with text | Canned text â†’ `PTOver` |
| Disconnect after TX clear | Embed `<CTRL-D>` in outbound data |
| Disconnect immediately | **Stub** â€” no `RC` until manually confirmed |
| Abort | Listen enabled â†’ `PN`; else â†’ `Pt` |
| Seize | `AG` (`ACHG`) while IRS |
| Disconnect with text | Canned text â†’ clean `<CTRL-D>` |
| Clear TNC TX | `TC` (`TCLEAR`) |
| Save chat | Local file dump of transcript |

**Alpha init defaults after Host open + compat:** `EAS OFF`, `PT200 ON`, `PTHUFF OFF`, `WORDOUT OFF`, `HPOLL OFF`, enter `Pt`, set calls, mirror wrap (`AA` / `ACRDisp`) as configured.

---

## 8. Compatibility check

Reference: [`docs/Compat_Memory_Map.md`](docs/Compat_Memory_Map.md).

1. Read four bytes at `$0006..$0009` (date YY MM DD + product).
2. Decode date digits as literal hexâ†’decimal display.
3. `$0009` unused bits = donâ€™t-care; match if **either** bits 7â€“5 **or** bits 4â€“0 pattern hits a known class.
4. Policy:

| Result | Behavior |
|---|---|
| Supported fingerprints (v7.0 / 7.0a / 7.1 / 7.2) | Continue; store version label |
| Listed unsupported PK (pre-v7) | **Hard fail** â€” refuse TNC session |
| Listed unsupported HK-232 (`â€¦ 69`) | Warn (needs hardware upgrade) + email `KJ7RBS@gmail.com` + **allow continue** |
| UDC-232 bit pattern | Warn + email + **allow continue** |
| Unknown fingerprint | Warn with 4-byte hex + email + **allow continue** |

GUI remains usable when TNC is disconnected or compat hard-fails (`tncConnected = false`). Prefer disabling Connect when not connected if simple.

---

## 9. Configuration and settings

All of the files below are under `{jarDir}/config/` (see §3). Do not reintroduce a `logs/` folder or a sibling `buddies.json`.

| Settings submenu | Alpha |
|---|---|
| **COM Port** | Port selector; default **9600 8N1**; speed/bits/parity/stop/flow popup |
| **Program** | Line/Message commit, listen-on-start, debug log on/off, canned with-text strings, canned CQ + CQ repeat, FEC 200/Retries, OPPOLL |
| **TNC** | Stub / later growth for large param editor; Alpha uses coded init + hand-edited `[INIT]` |

**Files**

| File | Role |
|---|---|
| `settings.json` | Program + COM + FEC + OPPOLL + canned strings |
| `buddies.json` | Buddy list (CRLF). Created with defaults if missing; never overwritten if present |
| `frequencies.txt` | Favorite frequencies (CRLF), always in kHz. Created when one is added |
| `heard.json` / `mentioned.json` | Listen inbound lists, cap 12 |
| `config.ini` | Created on app start if missing. **Re-read every TNC Connect.** `[INIT]` runs after coded init. Unknown sections ignored. Settings UI later |
| `debug-YYYYMMDD-HHMMSS.log` | Toggleable; new file each launch; no size limit/rotate; written only when enabled |

**Debug log:** Program settings toggle; `DebugLog` opens `{jarDir}/config/debug-YYYYMMDD-HHMMSS.log` when enabled. Not a `logs/` directory.

---

## 10. Explicit stubs / deferred features

Defer implementation details until docs/hardware trials exist:

- OPMODE / status field parsing for status bar
- Link block text for incoming ARQ detect
- `Rcve` (`RC`) = disconnect-now?
- Heard / Mentioned: Listen inbound only; persist `{jarDir}/config/heard.json` + `mentioned.json` (cap 12)
- `<C>onnect` frames: Listen inbound `?>… <C>`; session-only; never Mentioned
- Full Settings→TNC parameter push UI

Skeleton may show placeholder status values. Local outbound stays grey (no confirm recolor).

---

## 11. Implementation phases (when you ask to build)

1. **Maven skeleton** â€” Java 21, packages, shade jar, jSerialComm, AGPL LICENSE.
2. **UI shell offline** â€” Main + connection window layouts, commit modes, buffers, menus; `tncConnected` gate.
3. **Serial + Host framer** â€” enter Host, `HPOLL OFF`, reader loop, debug hex log.
4. **Compat + init** â€” fingerprint policy, callsign set, `Pt`, defaults.
5. **Pactor flows** â€” Listen / Connect / Unproto-FEC / control buttons that are not deferred.
6. **Status** — fill stubs as OPMODE / incoming-ARQ become known. No grey→green.

---

## 12. Success criteria (Alpha)

- Portable uberjar runs on Win10+ / macOS / Linux with Java 21 without a TNC (UI exercisable). Program I/O is `{jarDir}/config/` only (no `logs/`).
- With supported PK-232: open COM, pass compat, init, set callsign, Listen and/or ARQ connect.
- Line/Message commit; IRS hold in App TX buffer; ISS flush → grey transcript (stays grey).
- Control actions per map (except deferred disconnect-now / Morse ID / AAB).
- Save chat (user-chosen path); toggleable raw Host debug log under `{jarDir}/config/`.
- No non-goal features implemented.

---

## 13. Reference docs

- [`docs/PK232_HostMode_Reference.md`](docs/PK232_HostMode_Reference.md)
- [`docs/HostCommands - Trimmed.md`](docs/HostCommands%20-%20Trimmed.md)
- [`docs/Pactor_Chapter.md`](docs/Pactor_Chapter.md)
- [`docs/Compat_Memory_Map.md`](docs/Compat_Memory_Map.md)

