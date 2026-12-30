"""First contact with an SCS PTC-II over CRC-Hostmode. See docs/PTC-II_Plan.md, part 2.
The driver has its own check now: testStations.ps1 -CheckPtc2.

  look   Enters Hostmode, asks the modem about itself, and leaves Hostmode again. Changes no setting.
  fec    Also tries to start and stop Unproto from Hostmode. This keys the transmitter: no radio connected.
  changes  Finds out which settings really change when they are sent in Hostmode, where the modem only ever says OK.
         Each gets two other values in Hostmode, and is read at the prompt after each. Then all get their own back,
         also when it stops halfway. Transmits nothing.

Before Hostmode it reads every setting in terminal mode, because Hostmode can't. A modem that is already in Hostmode is
taken out of it for that, and put back. Every byte is recorded, except the connect text, which can be personal.
"""
import argparse
import datetime
import re
import sys
import time

PACTOR_III = range(30, 42)
MODES = {0: "STANDBY", 1: "AMTOR-ARQ", 2: "PACTOR-ARQ", 3: "AMTOR-FEC", 4: "PACTOR-FEC", 5: "RTTY/CW", 6: "LISTEN",
         7: "CHANNEL-BUSY"}
STATES = {0: "ERROR", 1: "REQUEST", 2: "TRAFFIC", 3: "IDLE", 4: "OVER", 5: "PHASE", 6: "SYNCH", 7: "IGNORE"}

# Main menu commands that only show their setting when sent without a value (manual, chapter 6).
# Left out because they act, or may act, at once: Amtor, BAUdot, BOOT, CLr, Connect, CWTerm, DD, Disconnect, FEc, Gate,
# MONitor, PSKTerm, PT, Qrt, RELOad, RESEt, RESTart, Unproto, UPDATE, VERIfy, and the mailbox and menu commands.
# TR only answers in AMTOR and RTTY. LICENSE shows the license key, and VERSION # says whether there is one.
SETTINGS = """VERSION_# MYCALL MYSELC MYLEVEL PTCHN PSKAMPL FSKAMPL APOWER EQUALIZE TXDELAY CSDELAY CYCLE LISTEN CONTYPE BOX REMOTE
LOCK CMSG CTEXT CWID CWSPEED CWWEIGHT CWMONI MARK SPACE TONES AQRG PHASE MAXUP MAXDOWN MAXTRY MAXSUM MAXERR MODE RLE
UMLAUTS PDUPLEX PDTIMER ARX ACHECK BC ADDLF BMSG SQUELCH USOS NULL LFIGNORE LIN HCR BELL CHOBELL MAIL BRIGHTN NAVTEX
ESCCHR CTRLCHR CHOCHR BKCHR QRTCHR STATUS TERM TNC SERBAUD""".split()
PRIVATE = ("CTEXT",)
PROMPT = re.compile(rb"cmd: \x01?$")


def crc(data):
    """CRC-16/X-25, as in the manual's Pascal example (10.9.8)."""
    c = 0xFFFF
    for b in data:
        c ^= b
        for _ in range(8):
            c = (c >> 1) ^ 0x8408 if c & 1 else c >> 1
    return c ^ 0xFFFF


def frame(body):
    body = bytes(body)
    check = crc(body)
    body += bytes([check & 0xFF, check >> 8])
    return b"\xAA\xAA" + body.replace(b"\xAA", b"\xAA\x00")


class Lost(Exception):
    pass


class Link:
    """The PC's side of CRC-Hostmode: one frame out, exactly one frame back."""

    def __init__(self, port, log):
        self.port, self.log, self.flag, self.first = port, log, 0, True
        # Set once. Changing it sets up the whole port again, which garbles what is still being sent (seen on FTDI).
        port.timeout = 0.01
        self.repeats = 0

    def write(self, data):
        self.log("TX", data)
        self.port.write(data)

    def read(self, seconds):
        """One byte, or None."""
        end = time.monotonic() + seconds
        b = self.port.read(1)
        while not b and time.monotonic() < end:
            b = self.port.read(1)
        if b:
            self.log("RX", b)
        return b[0] if b else None

    # ---- terminal mode

    def text(self, seconds):
        """What comes until it has been quiet for a moment."""
        got, end = bytearray(), time.monotonic() + seconds
        while time.monotonic() < end:
            b = self.read(0.3 if got else min(0.3, seconds))
            if b is not None:
                got.append(b)
            elif got:
                break
        return got.decode("latin1")

    def answer(self, line, seconds=3.0, record=True):
        """Sends a command at the cmd: prompt. What it shows, up to the next prompt."""
        self.write(line.encode("ascii") + b"\r")
        got, last = b"", time.monotonic()
        end = last + seconds
        while time.monotonic() < end:
            more = self.port.read(max(1, self.port.in_waiting))
            if more:
                self.log("RX", more if record else f"{len(more)} bytes, not recorded")
                got += more
                last = time.monotonic()
            elif time.monotonic() - last > 0.05 and PROMPT.search(got):  # Quiet after a prompt, so it isn't a prompt quoted in a text.
                break
            if got.endswith(b"cmd: \x01"):
                break
        return got.decode("latin1")

    # ---- Hostmode

    def reply(self):
        """(channel, code, data), "again" when the modem wants a repeat, or None."""
        def body():
            b = self.read(0.5)
            if b == 0xAA and self.read(0.5) != 0x00:
                raise ValueError("stuffing")
            if b is None:
                raise ValueError("cut short")
            return b

        run, end = 0, time.monotonic() + 0.5
        while run < 2:
            b = self.read(max(0.01, end - time.monotonic()))
            if b is None:
                return None
            run = run + 1 if b == 0xAA else 0
        got = bytearray()
        try:
            b = self.read(0.5)
            if b == 0xAA and self.read(0.5) == 0x55:
                return "again"
            got.append(b)
            got.append(body())
            code = got[1] & 0x0F
            if 1 <= code <= 5:
                while got[-1] != 0 or len(got) == 2:
                    got.append(body())
                data = bytes(got[2:-1])
            elif code in (6, 7, 8):
                got.append(body())
                for _ in range(got[2] + 1):
                    got.append(body())
                data = bytes(got[3:])
            else:
                data = b""
            check = body() | body() << 8
        except (ValueError, TypeError):
            return None
        return (got[0], code, data) if check == crc(got) else None

    def ask(self, channel, code, data):
        flags = self.flag << 7 | (0x40 if self.first else 0)
        out = frame([channel, code | flags, len(data) - 1, *data])
        for attempt in range(6):
            self.write(out)
            answer = self.reply()
            if answer not in (None, "again"):
                if answer[0] != channel:
                    # It ignores channels it doesn't have, and a repeat gets its last reply once more.
                    self.first = True
                    raise Lost(f"no such channel: {channel}")
                self.flag ^= 1
                self.first = False
                return answer
            self.repeats += 1
        raise Lost("the modem stopped answering")

    def command(self, channel, text):
        return self.ask(channel, 1, text.encode("ascii"))

    def news(self, seconds=0.0):
        """Everything waiting on any channel, polled for a while."""
        out, end = [], time.monotonic() + seconds
        while True:
            _, code, data = self.command(255, "G")
            waiting = [b - 1 for b in data if b] if code == 1 else []
            for channel in waiting:
                if channel != 254:
                    answer = self.command(channel, "G")
                    if answer[1]:
                        out.append(answer)
            if time.monotonic() >= end and (not waiting or time.monotonic() >= end + 2):
                return out
            time.sleep(0.05)

    def status(self):
        data = self.command(254, "G3")[2]
        if not data:
            return None
        s = data[0]
        return {"mode": MODES[s >> 4 & 7], "sending": bool(s & 8), "state": STATES[s & 7], "raw": data.hex(" ")}


class Probe:

    def __init__(self, link, say=print):
        self.link, self.say, self.channel, self.licensed = link, say, 4, False
        self.settings = {}  # What the modem shows for each of SETTINGS.

    def prompt(self):
        """True when the modem shows the main menu's prompt."""
        shown = ""
        for _ in range(3):  # The first may only tell the modem our speed.
            self.link.write(b"\r")
            shown += self.link.text(1.5)
            while shown and "cmd:" not in shown and (more := self.link.text(1.5)):
                shown += more  # The sign-on after switching on comes in pieces.
            if "cmd:" in shown:
                return True
        self.say(f"No cmd: prompt, but {shown!r}. Is it in Hostmode already?")
        return False

    def enter(self):
        """Terminal mode, the settings, then CRC-Hostmode, whichever mode the modem was in."""
        if not self.prompt():
            try:
                self.link.command(255, "G")
                self.say("Yes. Leaving it to read the settings.")
                self.find_channel()
                self.leave()
            except Lost:
                self.link.write(b"\x1bQUIT\r")
                self.link.text(2.0)
            if not self.prompt():
                raise SystemExit("The modem shows neither cmd: nor Hostmode.")
        self.read_settings()
        self.say("Switching to CRC-Hostmode.")
        self.link.write(b"JHOST4\r")
        time.sleep(0.3)
        self.link.text(0.3)
        self.link.first = True
        self.link.command(255, "G")
        self.say("CRC-Hostmode is up.")

    def read_settings(self):
        """A command without a value only shows the present one (manual 5.2). Needs the cmd: prompt."""
        self.say("Terminal mode. Reading the settings.")
        start = time.monotonic()
        for name in SETTINGS:
            shown = self.link.answer(name.replace("_", " "), record=name not in PRIVATE)
            if "cmd: " not in shown:
                # Not the main menu any more, so nothing else may be sent as if it were.
                raise SystemExit(f"{name} did not come back to cmd:, but {shown!r}")
            self.settings[name] = shown[:shown.rindex("cmd: ")].strip("\r\n\x04 ")
            self.say(f"  {name:<9} {'(not recorded)' if name in PRIVATE else repr(self.settings[name])}")
        self.licensed = "#5:V" in self.settings["VERSION_#"].replace(" ", "")
        self.say(f"{len(self.settings)} settings in {time.monotonic() - start:.1f} s")

    def ask(self, text, channel=None):
        channel = self.channel if channel is None else channel
        _, code, data = self.link.command(channel, text)
        later = self.link.news(0.3)
        kind = {0: "ok, no text", 1: "ok", 2: "ERROR"}.get(code, f"code {code}")
        self.say(f"  ch {channel:3} {text:<12} {kind}: {data.decode('latin1')!r}")
        for ch, c, d in later:
            self.say(f"      then on ch {ch}, code {c}: {d.decode('latin1')!r}")
        return data.decode("latin1") + "".join(d.decode("latin1") for _, _, d in later)

    def find_channel(self):
        """Only the Pactor channel answers %T, whatever PTChn was set to."""
        for channel in (31, 4, *range(1, 32)):
            if self.link.command(channel, "%T")[1] == 1:
                self.channel = channel
                self.say(f"The Pactor channel is {channel}.")
                return
        raise SystemExit("No channel answers as the Pactor channel.")

    def look(self):
        self.say("Hostmode commands from the manual:")
        self.ask("%V", 0)
        self.ask("V", 0)
        self.say("Normal commands with #, none of which changes anything:")
        for text in ("#VERSION #", "#LICENSE", "#MYCALL", "#MYLEVEL", "#PSKA", "#FSKA", "#REMOTE", "#BOX", "#LISTEN",
                     "#STATUS", "#CHOBELL", "#CONTYPE", "#MAXERR"):
            self.ask(text)
        self.ask("L", self.channel)
        self.say(f"  Status: {self.link.status()}")
        self.say(f"Pactor-III license: {'yes' if self.licensed else 'no'}")

    def watch(self, seconds, until=None):
        """Reports each change of status. True when the mode became {until}."""
        last, end = None, time.monotonic() + seconds
        while time.monotonic() < end:
            now = self.link.status()
            if now != last:
                self.say(f"    {time.monotonic() - self.zero:6.2f} s  {now}")
                last = now
            for ch, code, data in self.link.news():
                self.say(f"    {time.monotonic() - self.zero:6.2f} s  ch {ch}, code {code}: {data.decode('latin1')!r}")
            if until and now and until(now["mode"]):
                return True
            time.sleep(0.1)
        return False

    def fec(self, mode, count, text, abort):
        if mode in PACTOR_III and not self.licensed:
            self.say("Skipped: Pactor-III without a license could use up trial connects.")
            return
        self.say(f"Unproto {mode}*{count}{', aborted' if abort else ''}:")
        self.zero = time.monotonic()
        self.ask(f"#U *{count}")  # Both in one command are ignored.
        self.ask(f"#U {mode}")
        started = self.watch(3, lambda m: m == "PACTOR-FEC")
        self.say(f"  Started from Hostmode: {'YES' if started else 'NO'}")
        try:
            if started:
                self.say(f"  Text: {self.link.ask(self.channel, 0, text.encode('ascii'))}")
                if abort:
                    self.watch(3)
                self.ask("#DD" if abort else "#D")
                self.say(f"  Over by itself: {'YES' if self.watch(90, lambda m: m != 'PACTOR-FEC') else 'NO'}")
        finally:
            self.stop()

    def stop(self):
        """Never leaves the modem transmitting."""
        for _ in range(5):
            if (self.link.status() or {}).get("mode") not in ("PACTOR-FEC", "PACTOR-ARQ"):
                return
            self.link.command(self.channel, "#DD")  # D is refused: "CHANNEL NOT CONNECTED".
            time.sleep(1.5)
        self.say("!! STILL TRANSMITTING. Switch the modem off.")

    def leave(self):
        self.stop()
        self.link.command(self.channel, "JHOST0")
        self.link.write(b"\r")
        self.say(f"Left Hostmode: {self.link.text(2.0)!r}. Frames sent again: {self.link.repeats}")


# Every setting the program may change, with two values to try. The first that isn't the modem's own is used.
CHANGES = {"PSKAMPL": "150 160 170", "FSKAMPL": "70 80 90", "TXDELAY": "6 8 10", "CSDELAY": "6 8 10", "CONTYPE": "1 2 3",
           "MAXERR": "40 50 60", "CYCLE": "0 1 2", "MAXUP": "5 7 9", "MAXDOWN": "7 8 9", "MAXTRY": "3 4 5",
           "MAXSUM": "20 25 35", "APOWER": "50 60 70", "EQUALIZE": "0 1 2", "TONES": "0 1 4", "MARK": "1450 1500 1550",
           "SPACE": "1250 1300 1350", "AQRG": "0 1", "PHASE": "3 -4 5", "MODE": "0 1 2", "RLE": "0 1", "UMLAUTS": "0 1",
           "CWID": "1_1 2_2 3_1", "CWSPEED": "110 120 130", "CWWEIGHT": "45 55 60", "CHOBELL": "0 1", "BELL": "0 1",
           "CWMONI": "0 1 2", "BRIGHTN": "2 3 4", "MYLEVEL": "1 2", "BOX": "0 1", "REMOTE": "0 1", "CMSG": "0 1",
           "HCR": "0 1", "PDUPLEX": "0 1", "PDTIMER": "10 15 20", "ARX": "0 1", "LISTEN": "0 1"}


def value(name, shown):
    """What the modem shows for one of CHANGES, as its command takes it."""
    shown = re.sub("\x1e[\x80-\xff]", "", shown)
    pattern = r": *(\d+ +\d+)" if name == "CWID" else r"^\W*[^:]*: *\+?(-?\d+)" if name == "PHASE" else r"^\r*[^\r]*: *(-?\d+)"
    found = re.search(pattern, shown)
    return " ".join(found.group(1).split()) if found else None


def try_changes(probe, keep):
    """probe is in Hostmode, and has read all settings."""
    link, say = probe.link, probe.say
    own = {name: value(name, probe.settings[name]) for name in CHANGES}
    unknown = [name for name, now in own.items() if now is None]
    if unknown:
        raise SystemExit(f"Not understood, so nothing was changed: {unknown}")
    if value("LOCK", probe.settings["LOCK"]) != "0":
        raise SystemExit("The modem is locked, so nothing was changed.")
    with open(keep, "w", encoding="utf-8") as out:
        out.write("".join(f"{name} {now}\n" for name, now in own.items()))
    others = {name: [v.replace("_", " ") for v in tries.split() if v.replace("_", " ") != own[name]]
              for name, tries in CHANGES.items()}
    took = {name: [] for name in CHANGES}

    def hostmode(again):
        if again:
            link.write(b"JHOST4\r")
            time.sleep(0.4)
            link.text(0.3)
            link.first = True
            link.command(255, "G")

    try:
        for turn in range(2):
            hostmode(turn > 0)
            # Only one other value is left when there are two in all: then the second turn is its own again.
            tried = {name: (values + [own[name]])[turn] for name, values in others.items()}
            for name, new in tried.items():
                link.command(probe.channel, f"#{name} {new}")
            probe.leave()
            for name, new in tried.items():
                got = value(name, link.answer(name))
                took[name].append((new, got, got == new))
    finally:
        # At the prompt, where it can be checked.
        if link.answer("").find("cmd: ") < 0:
            probe.leave()
        left = []
        for name, now in own.items():
            for _ in range(3):
                if value(name, link.answer(name)) == now:
                    break
                link.answer(f"{name} {now}")
            else:
                left.append(f"{name} {now}")
        say("All settings are the modem's own again." if not left else f"!! NOT BACK: {left}. The values are in {keep}")
    for name, tries in took.items():
        good = len(tries) == 2 and all(ok for _, _, ok in tries)
        say(f"{'yes' if good else 'NO '} {name:<9} own {own[name]:<5} "
            + ", ".join(f"sent {new}: {got}" for new, got, _ in tries))
    say(f"Changed in Hostmode: {sum(len(t) == 2 and all(ok for *_, ok in t) for t in took.values())} of {len(took)}")


def recorder(path):
    out = open(path, "w", encoding="utf-8", buffering=1)

    def log(kind, data):
        out.write(f"{datetime.datetime.now().isoformat()} {kind} {data.hex(' ').upper() if isinstance(data, bytes) else data}\n")
    return log


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("what", choices=["look", "fec", "changes"])
    p.add_argument("port")
    p.add_argument("--baud", type=int, default=9600)
    p.add_argument("--no-radio", action="store_true", help="needed for fec: no radio is connected to the modem")
    p.add_argument("--only-fec", action="store_true", help="skip the look")
    p.add_argument("--stay", action="store_true", help="stop without leaving Hostmode, as a crash would")
    p.add_argument("--record", default="ptc2.log")
    a = p.parse_args()
    if a.what == "fec" and not a.no_radio:
        raise SystemExit("fec keys the transmitter. Disconnect the radio, then add --no-radio.")
    import serial
    log = recorder(a.record)

    def say(line):
        print(line, flush=True)
        log("--", line)
    with serial.Serial(a.port, a.baud, timeout=0.5) as port:
        probe = Probe(Link(port, log), say)
        if a.what == "changes":
            probe.say = lambda line: None  # The settings would fill the screen.
            probe.enter()
            probe.find_channel()
            probe.say = say
            try_changes(probe, a.record + ".own")
            return
        probe.enter()
        try:
            probe.find_channel()
            if not a.only_fec:
                probe.look()
            if a.what == "fec":
                probe.fec(1, 1, "PTC-II HOSTMODE UNPROTO TEST\r", False)
                probe.fec(1, 2, "PTC-II HOSTMODE UNPROTO TEST\r", False)
                probe.fec(3, 1, "PTC-II HOSTMODE UNPROTO TEST\r", False)
                probe.fec(1, 1, "THE QUICK BROWN FOX " * 10, True)
                probe.fec(30, 1, "PTC-II HOSTMODE UNPROTO TEST\r", False)
        finally:
            if a.stay:
                probe.stop()
                say("Left in Hostmode on purpose.")
            else:
                probe.leave()


if __name__ == "__main__":
    sys.exit(main())
