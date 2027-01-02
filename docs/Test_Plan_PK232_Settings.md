# Test plan: the PK-232's settings

> **What is still open is in [Live_Test_Plan.md](Live_Test_Plan.md)** since 2026-12-29. This page has the results of 2026-12-28.

For Monday, 2026-12-28. The order of the whole day is in [Test_Plan_Monday.md](Test_Plan_Monday.md). Everything here has only run on simulated TNCs so far. **Done means:** both PK-232s have exactly their own settings afterwards, and every scenario sends what it did before, apart from the setup.

**Needed:** both PK-232s (7.0a and 7.2) on COM ports and joined by the audio cable, **no radio on either**, and the laptop on its charger. A PTC-IIe for the last part, if there is time.

The ports below are examples: COM12 has the 7.0a, COM13 the 7.2.

## 1. Each PK-232 by itself

Nothing is transmitted.

```powershell
.\testStations.ps1 -CheckPk232 COM12
```

```powershell
.\testStations.ps1 -CheckPk232 COM13 -NoBuild
```

What it does:

1. Connects, reads all settings, and prints them.
2. Sets each of the 19 settings a user can change to two other values, and then back to its own.
3. Connects with an init file, and then "crashes".
4. Connects again twice, and is cut off halfway both times.
5. Connects, and types commands that change settings, as in the Debug Monitor.
6. Changes 26 settings for good, as another program might, and restores them from the backup.
7. After each part, asks the TNC for all settings and compares them with the first list.

| Look at | Why |
|---|---|
| Any `FAIL`, or `not understood` in `target\teststation\pk232-…\1\debug-….log` | The simulated answers are from the manual and from recordings of a few commands. A real one may write some of them differently, `AAB` and `UCMD` most likely |
| How long the first connect took | About 7 seconds longer than before is expected |
| `MYPTCALL` | If it was empty (`none`), it is again |

**If it stops halfway:** the first list it printed is the TNC's own settings. It is also in `1\debug-….log` in that run's folder.

## 2. The two together

First compared with the old recordings, without the setup:

```powershell
.\testStations.ps1 -Port1 COM12 -Port2 COM13 -Cable -NoBuild -Compare src\test\resources\pk232-baseline
```

```powershell
.\testStations.ps1 -Port1 COM13 -Port2 COM12 -Cable -NoBuild -Compare src\test\resources\pk232-baseline-swapped
```

`connect-first-time` has the PD bug check in it. With compression on by default, look that it still finds the bug, in about 4.0 s, and that `PH1` is set again afterwards.

Done in the night of 2026-12-28: all 44 passed both ways, and both sets of recordings were made again. The old ones are in git.

## 3. By hand, in the program

- **Settings → Modem…**, then **Edit modem settings…** Are the names clear? Is something missing?
- Change **Transmit delay** while connected and idle. It should say that it counts at once.
- Change it during a link. It should say that it counts from the next connect.
- **The callsign.** Out of date since 2026-12-30, because there are two now: see [Live_Test_Plan.md](Live_Test_Plan.md#your-two-callsigns). It goes to `MYPTCALL` only now, and `MYCALL` stays as it is. So this shows whether a real TNC works like that. Change **Local callsign** under **Settings → Program**, then connect:

  | Local callsign | Expect |
  |---|---|
  | `N0AAA` | `MYCall: N0AAA`, and the other station shows N0AAA in a link. The debug log has `MYPTCALL query: N0AAA` and no `ML` with a callsign |
  | `N0AAA/N0AAA-1` | A message, then `MYCall: N0AAA` |
  | `N0AAA/ZL` | No message, and the other station shows all 8 characters. Then the other station calls `N0AAA/ZL`, and it answers |
  | `N0AAAA/QRP` | A message, and no connect |

  Then call `N0BBBB/QRP`: a message, and nothing is sent.
- **Restore a backup…** after disconnecting. It should list only what differs.
- **Modem → Disconnect**, then **Connect** at once. It should show "connecting…", wait a moment, and connect. The same after cancelling a connect halfway.
- Close the program while connected, and look in the debug log how long it took from "TNC disconnect requested" to "Left Host Mode". The program waits 6 seconds at most. If it needs more, the TNC keeps PactorRATT's settings until the next connect, and the limit has to go up.
- An old `config.ini` with a line of your own, such as `MP 25`, in `config`: after the first start, that line should be in `config\modems\PK-232\init.ini`.

## 4. Settings on the air

Over the cable, one at a time, with a link and some text both ways:

| Set | Expect |
|---|---|
| `PT200` off on both | The link stays at 100 baud |
| The same long text with `PTHUFF` 1, which is the default now, and with 0, on both | It arrives unharmed both ways, and faster with 1. If it is damaged, the default needs another decision |
| `PTHUFF` 1, linked with the PTC-II | The PTC-II shows the text unharmed |
| `UCMD 0` at 1 | It goes to 200 baud sooner |
| `ARQTMO` at 20, and call N0ZZZ | The program reports no answer after about 20 seconds, not 60 |
| `PTROUND` on, and send FEC | The TNC listens again by itself |
| `AAB` as a short text, and the other station sends CTRL-E | The text comes back, if the firmware does this in Pactor. The manual says so |

**Results, 2026-12-28**, with a text of 722 characters:

| Set | Seen |
|---|---|
| `PTHUFF` 0 on both | 48 s, unharmed |
| `PTHUFF` 1, the default now | 37 and 38 s, unharmed |
| `PT200` off on both, `PTHUFF` 1 | 91 s, unharmed. It stays at 100 baud |
| `UCMD 0` at 1, `PTHUFF` 1 | 37 s, unharmed |
| `ARQTMO` at 20 | The call to N0ZZZ ends after 20 s |

The rest was done later, all with the expected result: `PTROUND` (`try-ptround`) [with two PK-232s](Live_Test_Plan.md#pk-232-with-pk-232-2026-12-29), and `PTHUFF` 1 and `AAB` (`try-aab`) [with the PTC-II](Live_Test_Plan.md#pk-232-with-ptc-ii-2027-01-01).

## 5. Left over: a PTC-IIe that another program left in Packet

It was never tried whether a PTC-IIe takes a call then. The driver doesn't look.
