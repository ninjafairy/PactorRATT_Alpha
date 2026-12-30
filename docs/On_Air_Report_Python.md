# Reporting a station to the check-in server, from Python

Your program can tell the check-in server which station is on the air, on what frequency, and what it is doing. Within seconds the station is on the public list of Pactor stations at <https://stations.pactorratt.com/live>.

A report is one small JSON message, sent as an HTTPS POST. It takes Python 3 and nothing else: no extra packages, no account and no key.

This describes the server as it is on 2026-12-29.

## 1. Send a test report

Save this as `station_report.py` and run it.

```python
import json
import threading  # for step 2
import time
import urllib.error
import urllib.request

URL = "https://updates.pactorratt.com/checkin/pactorratt"


def current_report():
    return {
        "callsign": "N0AAA",
        "station": "a1B2c3D4",          # 8 random letters and digits, made once and saved
        "cf_khz": 14089.5,              # the center of the signal, not the dial
        "activity": "Listening",
        "locator": "FN31pr",
        "mode": "PACTOR",
        "level": 1,
        "modem": "PK-232",
        "software": "YourProgram 1.0",
        "source": "ptr",                # "pytor" when you go live, see step 3
        "simulated": True,              # True for a test, False for a station on the air
    }


def send_report(report):
    now = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    body = json.dumps(dict(report, last_seen_utc=now)).encode()
    request = urllib.request.Request(URL, body, {"Content-Type": "application/json"})
    try:
        urllib.request.urlopen(request, timeout=10).close()
    except urllib.error.HTTPError as e:
        print("Report refused:", e.code, e.read().decode())
    except OSError as e:
        print("Report not sent:", e)


send_report(current_report())
```

If it prints nothing, the server took the report. About 10 seconds later the station is on the test page, <https://stations.pactorratt.com/test/live>. Reports with `"simulated": True` only ever go there, never on the public list.

## 2. Keep the station on the list

The server drops a station 12 minutes after its last report. So send one:

- every 5 minutes while the station is on the air
- a few seconds after something changes
- once with the activity `QRT` when it goes off the air

This loop does all three. Put it in place of the last line above.

```python
def keep_reporting():
    sent, sent_at = None, 0
    while True:
        now = current_report()
        if now != sent or (now and time.monotonic() - sent_at >= 300):
            send_report(now or dict(sent, activity="QRT"))
            sent, sent_at = now, time.monotonic()
        time.sleep(5)


threading.Thread(target=keep_reporting, daemon=True).start()
```

Then make `current_report()` yours:

- Fill in the values from your program's own variables, not from the text boxes of a window. The loop runs in a thread of its own, and most window toolkits can't be read from there.
- Return `None` while the station is off the air, and while the user has reports turned off.

The loop ends when your program does, so the last report needs three lines of its own. Run them when the program closes, before it disconnects the modem, while `current_report()` still returns something. They wait for the server's answer, which can take 10 seconds or more on a bad connection.

```python
last = current_report()
if last:
    send_report(dict(last, activity="QRT"))
```

## 3. Go live

Two values change in `current_report()`:

1. **`source`** becomes `pytor`, the name your program has on the server. (`ptr` stands for PactorRATT, the program the server was made for.) Wait until the person who gave you this file tells you that the server takes `pytor`. Before that, it refuses the report.
2. **`simulated`** becomes `False`.

Please also keep to this:

- Leave reports off until the user turns them on, and tell them that the list is public. It shows their callsign, grid square and frequency, and the callsign of the station they are in QSO with.
- Send `False` only for a station that is really on the air.

## What goes in a report

Every field is required except `status`. The server ignores fields it doesn't know.

| Field | What to send |
|---|---|
| `callsign` | The user's callsign in capitals, such as `W1AW` or `W1AW/P`. 3 to 16 characters |
| `station` | Exactly 8 letters and digits. It tells two copies with the same callsign apart. Make it once with `secrets.token_hex(4)` and save it with the user's settings. A new one at each start would put the station on the list twice |
| `cf_khz` | The center of the signal in kHz, as a number and not as text. On USB, add the middle of the modem's two tones to the dial frequency: 14087.29 with tones of 2110 and 2310 Hz is 14089.5. On LSB, subtract it |
| `activity` | What the station is doing, from the table below. At most 40 characters |
| `status` | Optional. The user's own words, such as `100W, dipole`. The server cuts it at 60 characters |
| `locator` | The grid square, always 6 characters and with this case: `FN31pr`. If you only have 4, add `mm`, the middle of the square |
| `mode` | Always `PACTOR` |
| `level` | The highest Pactor level the station can reach: 1, 2, 3 or 4, as a number and not as text |
| `modem` | The type of modem, such as `PTC-IIpro`, or `Sound card` if there is none. At most 32 characters |
| `software` | Your program's name and version. The list shows it. At most 64 characters |
| `last_seen_utc` | The time now in UTC, such as `2026-12-29T20:11:21Z`. `send_report` fills it in |
| `source` | Which program the report comes from: `ptr` in your tests, and `pytor` when you go live, see step 3 |
| `simulated` | `True` for a test, `False` for a station on the air |

### Activity

Use these texts where they fit, because the list knows them. Any other text is shown as it is.

| Text | Meaning |
|---|---|
| `Idle` | Connected to the modem, but not listening for other stations |
| `Listening` | Listening for other stations |
| `CQ` | Has just called CQ. Keep it for 5 minutes, or until something else happens, so that people get to see it |
| `Calling W1AW` | Calling a station |
| `QSO with W1AW` | Linked with a station. `QSO` alone is fine too |
| `FEC` | Sending to everyone |
| `QRT` | Off the air. It stays on the list for 15 minutes |

## What the server answers

| Answer | Meaning |
|---|---|
| 204 | It took the report |
| 400 | A field is missing or wrong. The answer says which, such as `"level" isn't a whole number from 1 to 4` |
| 404 or 405 | The address is wrong, or the request isn't a POST |
| 415 | The `Content-Type` header isn't `application/json` |
| 429 | Too many reports. The limit is 20 a minute from one internet address. The loop in step 2 sends 12 at most |
| 500 or higher | The server has a problem |

400 to 415 mean a mistake to fix in your program. After a 429, a 500 or higher, or no answer at all, just wait for the next report. It has everything in it, so there is no need to send the old one again or to tell the user.
