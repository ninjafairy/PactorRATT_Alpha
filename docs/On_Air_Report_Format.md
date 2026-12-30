# On-air report: what PactorRATT sends

For the PtR-Launcher project, which has the server side. This is the request PactorRATT will make, so that the server can turn it into the live list of stations. How PactorRATT decides what to send is in [On_Air_Reports_Plan.md](On_Air_Reports_Plan.md).

**Status:** PactorRATT sends this since 2026-12-26, when the user has turned it on. No build with it has been released, and the server doesn't take it yet. A test in PactorRATT compares the example below with what is really sent.

The fields and their order follow the station list that is already public at `https://stations.pactorratt.com/`, plus `status`, `modem`, `source` and `simulated`.

## The request

```
POST https://updates.pactorratt.com/checkin/pactorratt
Content-Type: application/json
User-Agent: PactorRATT/0.0.122
```

```json
{
  "callsign": "KJ7RBS",
  "station": "7qK2m9Xa",
  "cf_khz": 14089.5,
  "activity": "Listening",
  "status": "100W, dipole. Back at 20:00Z",
  "locator": "DN22rn",
  "mode": "PACTOR",
  "level": 1,
  "modem": "PK-232",
  "software": "PactorRATT_Alpha 0.0.122",
  "last_seen_utc": "2026-12-26T20:11:21Z",
  "source": "ptr",
  "simulated": false
}
```

One JSON object for one station, in UTF-8 without a byte order mark. Every field is always there.

| Field | What it is |
|---|---|
| `callsign` | The user's own, in capitals: 3 to 16 of `A-Z`, `0-9` and `/`, with at least one letter and one digit. PactorRATT leaves out `/P` and the like, so it sends `N7ML` for `N7ML/P` |
| `station` | 8 random characters of `A-Z`, `a-z` and `0-9`. Upper and lower case count as different. Made once for each copy of PactorRATT and then kept, also through updates. It tells two stations with the same callsign apart |
| `cf_khz` | A number: the center of the signal in kHz, to 1 Hz at most. It is the dial frequency plus the middle of the modem's two tones, for a radio on USB |
| `activity` | One of the texts below, at most 40 characters |
| `status` | What the user wrote about the station, or `""`. At most 60 characters: `A-Z`, `a-z`, `0-9`, space and `. , ? ! ' - : / ( ) @ # + = % *`, with no space at either end |
| `locator` | A Maidenhead locator, always 6 characters such as `DN22rn`, and never empty. Someone who enters only 4 gets `mm` added, the middle of the square |
| `mode` | Always `PACTOR` |
| `level` | A whole number from 1 to 4: the highest Pactor level the modem is set up to reach. It isn't the level of the current link |
| `modem` | The type of the connected modem: `PK-232`, `PK-900`, `DXP38`, `PTC-II`, `PTC-IIe`, `PTC-IIex`, `PTC-IIpro`, `PTC-IIusb`, `PTC-IIIusb` or `P4dragon`. A later build may have others, so take any text of up to 32 characters |
| `software` | `PactorRATT_Alpha`, a space, and the build. An experimental build has its ID there, such as `multimodem-test1` |
| `last_seen_utc` | When it was sent, by the PC's clock |
| `source` | Always `ptr` |
| `simulated` | `true` or `false`, never text. `true` means a test station that isn't on the air: see below |

### `activity`

| Text | Meaning |
|---|---|
| `Idle` | The modem is connected and not listening for other stations |
| `Listening` | It is listening |
| `CQ` | It has just called CQ. This stays for up to 5 minutes |
| `Calling W1AW` | It is calling a station |
| `QSO with W1AW` | It is linked with a station. Only `QSO` when the modem didn't say with whom |
| `FEC` | It is sending to anyone listening |
| `QRT` | It has gone off the air: the modem was disconnected, PactorRATT was closed, or the user turned reports off |

A later build may have other texts, so show one that isn't known as it is.

## When one comes

- Every 5 minutes while the station is on the air.
- 5 seconds after the last change of frequency, link, listening or status text.
- At once for `CQ` and for a `QRT` at closing.

Reports only come from users who turned them on. They are off by default.

## Simulated reports

PactorRATT's test stations send reports too, to the same address, with `"simulated": true`. They run on simulated modems, or on real ones joined by an audio cable without a radio. Everything else in the report looks real, down to the callsigns N0AAA and N0BBB.

- **Look at `simulated` first.** A report with `true` goes to the duplicate of the service, and never to the public list or its database.
- Only the body says which kind it is. nginx passes requests on without looking at the body, so the service has to split them.
- **Refuse a report without the field**, or with anything but `true` or `false`, with a 400. Then a mistake can't put a test on the public list.
- The normal program always sends `false`. A test station always sends `true`, and that can't be switched off.
- Until the server does this, test stations only send to their own PC.

## The status text

This is the one field that people write themselves, and it goes on a public page. PactorRATT only sends the characters above, but anyone can send the server something else.

- Check it by the rule in the table and refuse a report that breaks it, with a 400.
- Escape it on the page all the same, like every other text.
- It can hold anything a person types, such as a web or email address. Show it as plain text, not as a link.
- A `QRT` still has it, so "Back at 20:00Z" stays on the list for as long as the station does.

## What the server needs to do

- **Keep one entry for each `callsign` and `station` together.** A report replaces the one before it. Compare `station` with its case: `7qK2m9Xa` and `7QK2M9XA` are two stations.
- **Set `last_seen_utc` itself** when a report arrives. A PC's clock can be wrong.
- **Keep a `QRT` station for 15 or 30 minutes**, then drop it. Which one is the server's choice.
- **Drop a station that went silent.** After a crash, a power cut or a lost internet connection there is no `QRT`. Reports are 5 minutes apart, so 12 minutes allows for one that got lost.
- **Take a report after a `QRT` as normal.** The station is back on the air.
- **Answer with any 2xx** once it is stored. PactorRATT ignores the body.
- **Ignore other fields it doesn't know**, so that a later build can add some.

PactorRATT doesn't follow redirects, and doesn't send a report again that failed. The next one has everything in it.

**Rate limits:** the launcher's check-in allows 6 a minute from one address. That is tight here, because changes can come 5 seconds apart, and several stations can share an address. 20 a minute with a burst of 10 would be safe.

**No machine ID.** Item 12 of `pactorratt-changes.md` asks for the launcher's. It is left out on purpose, because it would tie a callsign and its activity to one computer. `station` is random and says nothing about the computer.
