"""Makes a log that a volunteer sent back readable: config/modems/<modem>/log-<date>-<time>.txt, written by ModemLog.

  python read_modem_log.py LOG            what happened, step by step, without the questions that are asked all the time
  python read_modem_log.py LOG --all      with them
  python read_modem_log.py LOG --settings only what the modem showed about its settings
  python read_modem_log.py LOG --from 12:30:05 --to 12:31

It understands the SCS modems (their prompt, then CRC-Hostmode) and the HAL DXP38. Anything it can't make out is shown
as bytes. It also reads the capture.log files of the test rig, which have the same kind of lines.
"""
import argparse
import re
import sys

HEX = re.compile(r"[0-9A-F]{2}(?: [0-9A-F]{2})*")
LINE = re.compile(r"(\d{4}-\d\d-\d\d)T(\d\d:\d\d:\d\d\.\d{3}) (\S+) +(.*)")

MODES = {0: "standby", 1: "AMTOR ARQ", 2: "Pactor ARQ", 3: "AMTOR FEC", 4: "Pactor FEC", 5: "RTTY/CW", 6: "listen",
         7: "standby, channel busy"}
STATES = {0: "error", 1: "request", 2: "traffic", 3: "idle", 4: "over", 5: "phasing", 6: "synch", 7: "-"}
CODES = {0: "ok", 1: "answer", 2: "REFUSED", 3: "link news", 4: "monitor", 5: "monitor", 6: "heard", 7: "text", 8: "sent"}


def text(data):
    return data.decode("latin1").encode("unicode_escape").decode()


class Scs:
    """The prompt until JHOST4, then packets with a CRC."""

    def __init__(self):
        self.waiting = b""

    @staticmethod
    def crc(data):
        c = 0xFFFF
        for b in data:
            c ^= b
            for _ in range(8):
                c = (c >> 1) ^ 0x8408 if c & 1 else c >> 1
        return c ^ 0xFFFF

    @staticmethod
    def status(d):
        s = d[0]
        more = f", level {d[1]}, speed {d[2]}" if len(d) > 2 else ""
        offset = f", offset {d[3] - 256 if d[3] > 127 else d[3]} Hz" if len(d) > 3 and d[3] != 0x80 else ""
        return f"status {s:02X}: {MODES[s >> 4 & 7]}{', SENDING' if s & 8 else ''}, {STATES[s & 7]}{more}{offset}"

    def packets(self, data, from_modem):
        """Yields what each packet says; the rest waits for more."""
        while data:
            at = data.find(b"\xAA\xAA")
            if at < 0:
                yield f"not a packet: {text(data)}"
                return
            if at > 0:
                yield f"before a packet: {text(data[:at])}"
            body, i, bad = bytearray(), at + 2, False
            if data[i:i + 2] == b"\xAA\x55":
                yield "asks for a repeat"
                data = data[i + 2:]
                continue
            need = None
            while i < len(data) and (need is None or len(body) < need):
                b = data[i]
                i += 1
                if b == 0xAA:
                    if i >= len(data) or data[i] != 0:
                        bad = True
                        break
                    i += 1
                body.append(b)
                if need is None:
                    code = body[1] & 0x0F if len(body) > 1 else None
                    counted = not from_modem or code in (6, 7, 8)
                    if code is not None and counted and len(body) == 3:
                        need = 3 + body[2] + 1 + 2
                    elif code is not None and not counted:
                        if code == 0:
                            need = 4
                        elif len(body) > 2 and b == 0:
                            need = len(body) + 2
            if bad or need is None or len(body) < need:
                self.waiting = data[at:]
                return
            data = data[i:]
            right = self.crc(body[:-2]) == body[-2] | body[-1] << 8
            channel, code = body[0], body[1]
            if from_modem:
                payload = bytes(body[2:-3] if 1 <= code & 15 <= 5 else body[3:-2] if code & 15 else b"")
                said = self.status(payload) if channel == 254 and payload else f"{CODES.get(code & 15, code)} {text(payload)}".strip()
            else:
                payload = bytes(body[3:-2])
                said = ("command " if code & 1 else "text ") + text(payload)
            yield f"ch {channel}: {said}" + ("" if right else "  (WRONG CRC)")

    def sent(self, data):
        self.waiting = b""
        if data.startswith(b"\xAA\xAA"):
            yield from self.packets(data, False)
        else:
            yield "typed " + text(data)

    def received(self, data):
        data = self.waiting + data
        self.waiting = b""
        if data.startswith(b"\xAA"):
            yield from self.packets(data, True)
        else:
            yield "shows " + text(data)


class Hal:
    """HAL's document E2005: $80 and the next byte are a word, $81 and the next byte are that byte, all others are text."""

    END = -1
    # What each word means, and how many belong to it. END: all up to $8000.
    BOTH = {0x05: ("stop test", 0), 0x06: ("abort", 0), 0x07: ("disconnect", 0), 0x09: ("RESET", 0), 0x0C: ("over", 0),
            0x42: ("answer calls: off", 0), 0x52: ("answer calls: on", 0), 0x48: ("Listen: off", 0),
            0x58: ("Listen: on", 0), 0x49: ("copy of sent text: off", 0), 0x59: ("copy of sent text: on", 0),
            0x4D: ("tuning reports: off", 0), 0x5D: ("tuning reports: on", 0), 0x47: ("clear text at the end: off", 0),
            0x57: ("clear text at the end: on", 0), 0x80: ("CLOVER", 0), 0x81: ("AMTOR", 0), 0x83: ("P-MODE standby", 0),
            0x84: ("FSK modes", 0), 0x87: ("take the link", 0), 0x88: ("end the link as receiver", 0),
            0xC2: ("WRU: off", 0), 0xD2: ("WRU: on", 0), 0xCA: ("PTT: off", 0), 0xDA: ("PTT: on", 0),
            0xCC: ("+? in text: off", 0), 0xDC: ("+? in text: on", 0)}
    SENT = {0x13: ("my callsign", END), 0x19: ("call", END), 0x1A: ("call, long path", END), 0x1C: ("send FEC", END),
            0xEB: ("filter", 1), 0xEC: ("tones", 4), 0xEE: ("other codes", 1), 0xF5: ("tries for a call", 1), 0xF6: ("FEC speed", 1),
            0xF7: ("FEC repeats", 1), 0x02: ("fault?", 0), 0x7D: ("lights?", 0), 0x76: ("LOD version?", 0),
            0x77: ("S28 version?", 0), 0x78: ("BOOT version?", 0), 0x7B: ("product?", 0), 0xA0: ("hardware?", 0),
            0xA4: ("serial number?", 0)}
    # Confirmed without what belonged to it, or perhaps with it: see lines().
    HEARD = {0x13: ("my callsign", 0), 0x19: ("call", 0), 0x1A: ("call, long path", 0), 0x1C: ("send FEC", 0),
             0xEB: ("filter", 0), 0xEC: ("tones", 0), 0xEE: ("other codes", 0), 0xF5: ("tries for a call", 0), 0xF6: ("FEC speed", 0),
             0xF7: ("FEC repeats", 0), 0x02: ("fault", 1), 0x23: ("LINK DISCONNECTED", END), 0x24: ("LINK FAILED", END),
             0x25: ("signal lost", END), 0x2B: ("LINKED TO", END), 0x2D: ("called in", END), 0x2E: ("hears", END),
             0x30: ("received text:", 0), 0x31: ("own text:", 0), 0x76: ("LOD version", 2), 0x77: ("S28 version", 2),
             0x78: ("BOOT version", 2), 0x7A: ("status", 1), 0x7B: ("product", 2), 0x7D: ("lights", 1),
             0x7E: ("tuning offset", 1), 0x7F: ("REFUSED", 2), 0xA0: ("hardware", 2), 0xA4: ("serial number", END)}
    STATUS = {0: "idle", 1: "traffic", 2: "repeat", 3: "error", 4: "phasing", 5: "over", 8: "100 baud", 9: "200 baud",
              0x0A: "Huffman on", 0x0B: "Huffman off", 0x0C: "standby, listening", 0x0D: "standby", 0x0E: "SENDING END",
              0x0F: "RECEIVING END", 0x12: "SENDING FEC (12)", 0x14: "SENDING FEC"}
    WHY = {0x30: "unknown command", 0x31: "wrong value", 0x32: "not while linked", 0x33: "only while linked",
           0x34: "not in this mode", 0x35: "not in this code", 0x36: "memory not written"}
    CODES = {1: "CLOVER", 2: "AMTOR", 3: "AMTOR 625 or FEC", 4: "P-MODE", 5: "P-MODE FEC", 6: "AMTOR SEL-FEC"}
    LIGHTS = ((0x20, "STBY"), (0x10, "CALL"), (0x08, "LINK"), (0x04, "ERROR"), (0x02, "TX"), (0x01, "RX"))

    def __init__(self):
        self.waiting = b""
        # What was last sent behind each command.
        self.behind = {}

    def named(self, word, name, rest):
        if not rest:
            return name
        if word == 0x7A:
            return "status " + self.STATUS.get(rest[0], f"{rest[0]:02X}")
        if word == 0x7D:
            return "lights " + (" ".join(n for bit, n in self.LIGHTS if rest[0] & bit) or "none")
        if word == 0x7F:
            return f"REFUSED $80{rest[0]:02X}: {self.WHY.get(rest[1], f'{rest[1]:02X}')}"
        if word in (0x2D, 0x2E):
            return " ".join([name] + [self.CODES.get(b, f"{b:02X}") for b in rest])
        if word in (0x2B, 0x13, 0x19, 0x1A, 0xA4):
            return f"{name} {text(bytes(rest))}".strip()
        if word in (0xEB, 0xEE, 0xF5, 0xF6, 0xF7):
            return f"{name} {rest[0]}"
        if word == 0xEC and len(rest) == 4:
            return f"{name} {rest[0] << 8 | rest[1]} and {rest[2] << 8 | rest[3]} Hz"
        return " ".join([name] + [f"{b:02X}" for b in rest])

    def lines(self, data, known):
        """@return what it says, and what is still missing its end"""
        said, plain, i = [], bytearray(), 0

        def end_text():
            if plain:
                said.append("text " + text(bytes(plain)))
                plain.clear()

        while i < len(data):
            if data[i] not in (0x80, 0x81):
                plain.append(data[i])
                i += 1
                continue
            if i + 1 == len(data):
                break
            if data[i] == 0x81:
                plain.append(data[i + 1])
                i += 2
                continue
            word, at = data[i + 1], i + 2
            name, belonging = known.get(word) or self.BOTH.get(word) or (f"$80{word:02X}", 0)
            repeated = self.behind.pop(word, b"") if known is self.HEARD else b""
            if repeated and data[at:at + len(repeated)] == repeated:
                # A modem may confirm a command together with its value.
                name, at = name + " (repeated with its value)", at + len(repeated)
            rest = bytearray()
            whole = belonging == 0
            while not whole and at + 1 < len(data) and data[at] == 0x80:
                b = data[at + 1]
                at += 2
                whole = belonging == self.END and b == 0
                if not whole:
                    rest.append(b)
                    whole = len(rest) == belonging
            if not whole and at + 1 >= len(data):
                break
            if known is self.SENT and rest:
                self.behind[word] = bytes(data[i + 2:at])
            end_text()
            said.append(self.named(word, name, rest) if whole else f"{name} {bytes(rest).hex(' ')} (its end is missing)")
            i = at
        end_text()
        return said, data[i:]

    def sent(self, data):
        said, rest = self.lines(data, self.SENT)
        return said + ([f"not whole: {rest.hex(' ')}"] if rest else [])

    def received(self, data):
        said, self.waiting = self.lines(self.waiting + data, self.HEARD)
        return said


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("log")
    p.add_argument("--all", action="store_true")
    p.add_argument("--settings", action="store_true")
    p.add_argument("--from", dest="start", default="")
    p.add_argument("--to", dest="end", default="99")
    a = p.parse_args()
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    lines = open(a.log, encoding="utf-8", errors="replace").read().splitlines()
    about = [line for line in lines if line.startswith("#")]
    modem = Hal() if any("DXP38" in line for line in about) else Scs()
    if not a.settings:
        print("\n".join(about))
    poll = re.compile(r"ch 25[45]: command G3?|lights\?")
    # Only which channels have news. What that is comes next.
    nothing_new = re.compile(r"ch 255: (ok|answer.*)")
    shown, last_status = [], None
    # What was sent last and what has come since, in as many pieces as it came.
    asked, came, came_at = None, b"", ""

    def flush():
        nonlocal asked, came, last_status
        said = list(modem.received(came)) if came else []
        news = []
        for one in said:
            if ": status " in one or one.startswith("lights "):
                if one == last_status and not a.all:
                    continue
                last_status = one
            elif nothing_new.fullmatch(one) and not a.all:
                continue
            news.append((came_at, "<-", one))
        if asked and (a.all or not poll.fullmatch(asked[1])):
            shown.append((asked[0], "->", asked[1]))
        shown.extend(news)
        asked, came = None, b""

    for line in lines:
        m = LINE.fullmatch(line)
        if not m:
            continue
        _, when, kind, rest = m.groups()
        if kind == "TX" and HEX.fullmatch(rest):
            flush()
            asked = (when, " ".join(modem.sent(bytes.fromhex(rest))))
        elif kind == "RX" and HEX.fullmatch(rest):
            came_at = came_at if came else when
            came += bytes.fromhex(rest)
            if isinstance(modem, Hal):
                # It speaks whenever it wants, so each piece has a time of its own.
                flush()
        else:
            flush()
            shown.append((when, kind, rest.replace("\\n", "\n" + " " * 21)))
    flush()
    if modem.waiting:
        shown.append((came_at, "<-", f"not whole: {modem.waiting.hex(' ')}"))
    # A DXP38 gets its text a few characters at a time.
    joined = []
    for when, kind, said in shown:
        if isinstance(modem, Hal) and joined and joined[-1][1] == kind and said.startswith("text ") \
                and joined[-1][2].startswith("text ") and not joined[-1][2].endswith("\\r"):
            joined[-1] = (joined[-1][0], kind, joined[-1][2] + said[5:])
        else:
            joined.append((when, kind, said))
    for when, kind, said in joined:
        if not a.start <= when <= a.end:
            continue
        if a.settings:
            if kind == "<-" and said.startswith("shows ") and ":" in said:
                said = re.sub(r"\\x04 ?|\\x01|\\x1e\\x..", "", said[6:]).replace("\\n", "").replace("\\r", " ")
                print(re.sub(r"\s*cmd:\s*$", "", said).strip())
        else:
            print(f"{when} {kind:<4} {said}")


if __name__ == "__main__":
    main()
