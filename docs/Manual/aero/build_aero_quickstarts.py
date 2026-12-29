#!/usr/bin/env python3
"""Builds the two Frutiger Aero quick start guides from quickstart.html and aero.css.

    python build_aero_quickstarts.py

Writes ../PactorRATT_Quickstart_PK.pdf and ../PactorRATT_Quickstart_SCS.pdf. Needs Google Chrome,
which turns the pages into a PDF. It runs hidden, with a profile of its own that is deleted again.
The drawings are made here. The pictures of windows are in pictures/ (see README.md).
"""
from __future__ import annotations

import math
import random
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
ICON = ROOT / "src/main/resources/icona_120x120.jpg"
CHROMES = [Path(p) for p in (
    r"C:\Program Files\Google\Chrome\Application\chrome.exe",
    r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe",
    r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe")]
W, H = 850, 1100  # one hundredth of an inch
INK = {"gelW": "#12314f", "gelO": "#4a2a00", "gelG": "#173d06"}  # text on the light buttons

DEFS = """<defs>
<linearGradient id="sky" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#0a4fc0"/><stop offset=".3" stop-color="#1c93e6"/><stop offset=".62" stop-color="#6fd0f6"/><stop offset=".86" stop-color="#d9f6ff"/><stop offset="1" stop-color="#f4feff"/></linearGradient>
<radialGradient id="sun" cx=".5" cy=".5" r=".5"><stop offset="0" stop-color="#fff" stop-opacity=".95"/><stop offset=".25" stop-color="#eafcff" stop-opacity=".55"/><stop offset="1" stop-color="#bff0ff" stop-opacity="0"/></radialGradient>
<linearGradient id="hill1" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#c9ee52"/><stop offset=".35" stop-color="#7cc832"/><stop offset="1" stop-color="#2f8a2a"/></linearGradient>
<linearGradient id="hill2" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#9be3b0"/><stop offset="1" stop-color="#36a27a"/></linearGradient>
<linearGradient id="hill3" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#e2f77c"/><stop offset=".5" stop-color="#8fd43a"/><stop offset="1" stop-color="#3f9b2f"/></linearGradient>
<linearGradient id="rib1" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#fff" stop-opacity="0"/><stop offset=".45" stop-color="#fff" stop-opacity=".6"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
<linearGradient id="rib2" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#c8f560" stop-opacity="0"/><stop offset=".55" stop-color="#d3f97a" stop-opacity=".62"/><stop offset="1" stop-color="#8fe8ff" stop-opacity=".05"/></linearGradient>
<radialGradient id="bub" cx=".5" cy=".5" r=".5"><stop offset="0" stop-color="#fff" stop-opacity=".03"/><stop offset=".72" stop-color="#e8fbff" stop-opacity=".12"/><stop offset=".93" stop-color="#fff" stop-opacity=".5"/><stop offset="1" stop-color="#fff" stop-opacity=".85"/></radialGradient>
<linearGradient id="gel" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#8fdcfa"/><stop offset=".49" stop-color="#36a9e8"/><stop offset=".51" stop-color="#0b78d2"/><stop offset="1" stop-color="#48bdf0"/></linearGradient>
<linearGradient id="gelG" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#d8f59a"/><stop offset=".49" stop-color="#8ed03d"/><stop offset=".51" stop-color="#5cab25"/><stop offset="1" stop-color="#a5de52"/></linearGradient>
<linearGradient id="gelW" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff"/><stop offset=".49" stop-color="#e4f5fd"/><stop offset=".51" stop-color="#c6e8f8"/><stop offset="1" stop-color="#eefaff"/></linearGradient>
<linearGradient id="gelO" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffe3a8"/><stop offset=".49" stop-color="#ffb63f"/><stop offset=".51" stop-color="#f29412"/><stop offset="1" stop-color="#ffc861"/></linearGradient>
<marker id="tip" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="5.5" markerHeight="5.5" orient="auto-start-reverse"><path d="M0 0 10 5 0 10z" fill="#0b63c4"/></marker>
<linearGradient id="mast" x1="0" x2="1"><stop offset="0" stop-color="#fff"/><stop offset="1" stop-color="#9ec9e6"/></linearGradient>
</defs>"""


def bubble(x: float, y: float, r: float) -> str:
    return (f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}" fill="url(#bub)"/>'
            f'<ellipse cx="{x - r * .3:.1f}" cy="{y - r * .48:.1f}" rx="{r * .4:.1f}" ry="{r * .22:.1f}" fill="#fff" opacity=".62" transform="rotate(-24 {x - r * .3:.1f} {y - r * .48:.1f})"/>'
            f'<circle cx="{x + r * .42:.1f}" cy="{y + r * .46:.1f}" r="{r * .08:.1f}" fill="#fff" opacity=".7"/>')


def ribbons(y: float, tilt: float) -> str:
    out = []
    for i, fill in enumerate(("rib1", "rib2", "rib1")):
        a = y + i * 34
        out.append(f'<path d="M-20 {a:.0f} C 200 {a - 120 - tilt:.0f} 420 {a + 130:.0f} {W + 20} {a - 60 + tilt:.0f} L {W + 20} {a - 36 + tilt:.0f} '
                   f'C 430 {a + 172 + i * 12:.0f} 210 {a - 84 - tilt:.0f} -20 {a + 26:.0f} Z" fill="url(#{fill})"/>')
    return "".join(out)


def grass(rng: random.Random, base: float, count: int, tall: float) -> str:
    out = []
    for _ in range(count):
        x, h, lean = rng.uniform(-10, W + 10), rng.uniform(.45, 1) * tall, rng.uniform(-26, 26)
        y = base + rng.uniform(-4, 26)
        w = rng.uniform(2.4, 5)
        out.append(f'<path d="M{x - w:.1f} {y + 40:.1f} Q{x + lean * .2:.1f} {y - h * .5:.1f} {x + lean:.1f} {y - h:.1f} Q{x + lean * .35 + w:.1f} {y - h * .45:.1f} {x + w:.1f} {y + 40:.1f}Z" '
                   f'fill="{rng.choice(("#5db52e", "#78c93a", "#9adf4c", "#3f9b2f", "#b9ec66"))}" opacity="{rng.uniform(.75, 1):.2f}"/>')
    return "".join(out)


def page_art(seed: int) -> str:
    rng = random.Random(seed)
    lift = (0, 14, -8)[seed % 3]
    bubbles = "".join(bubble(x, rng.uniform(20, 1010), rng.uniform(9, 30)) for x in (14, 26, 834, 822, 18, 838, 30))
    return (f'<svg class="art" viewBox="0 0 {W} {H}" preserveAspectRatio="none">{DEFS}<rect width="{W}" height="{H}" fill="url(#sky)"/>'
            f'<circle cx="{(700, 150, 480)[seed % 3]}" cy="40" r="430" fill="url(#sun)"/>{ribbons(250 + seed * 90, seed * 16)}{bubbles}'
            f'<path d="M0 {985 + lift} C 180 {925 + lift} 380 {1015 - lift} 560 {972 + lift} S 800 {935 - lift} {W} {975 + lift} V{H} H0Z" fill="url(#hill2)" opacity=".85"/>'
            f'<path d="M0 {1040 - lift} C 220 {965 - lift} 420 {1062 + lift} 640 {1012 - lift} S 800 {1002 + lift} {W} {1028 - lift} V{H} H0Z" fill="url(#hill1)"/>'
            f'<path d="M0 {1040 - lift} C 220 {965 - lift} 420 {1062 + lift} 640 {1012 - lift} S 800 {1002 + lift} {W} {1028 - lift}" fill="none" stroke="#f3ffd0" stroke-width="2.4" opacity=".8"/></svg>')


def tower(x: float, top: float, foot: float) -> str:
    """A lattice mast with a beam on it, and rings of signal from the beam."""
    half, steps, out = 27, 9, []
    rings = "".join(f'<circle cx="{x}" cy="{top}" r="{r}" fill="none" stroke="#fff" stroke-width="{5.5 - i * .55:.1f}" opacity="{.62 - i * .085:.2f}"/>' for i, r in enumerate(range(46, 330, 47)))
    out.append(f'<path d="M{x - 3} {top} L{x - half} {foot} M{x + 3} {top} L{x + half} {foot}" stroke="url(#mast)" stroke-width="5" fill="none" stroke-linecap="round"/>')
    out.append(f'<path d="M{x - 3} {top} L{x - half} {foot} M{x + 3} {top} L{x + half} {foot}" stroke="#fff" stroke-width="3.4" fill="none"/>')
    for i in range(steps):
        a, b = top + (foot - top) * i / steps, top + (foot - top) * (i + 1) / steps
        wa, wb = 3 + (half - 3) * i / steps, 3 + (half - 3) * (i + 1) / steps
        out.append(f'<path d="M{x - wa:.1f} {a:.1f} L{x + wb:.1f} {b:.1f} M{x + wa:.1f} {a:.1f} L{x - wb:.1f} {b:.1f} M{x - wb:.1f} {b:.1f} H{x + wb:.1f}" stroke="#fff" stroke-width="1.9" fill="none"/>')
    beam = f'<path d="M{x - 92} {top} H{x + 92}" stroke="#fff" stroke-width="5" stroke-linecap="round"/>'
    for dx, h in ((-88, 44), (-44, 39), (6, 35), (48, 31), (88, 28)):
        beam += f'<path d="M{x + dx} {top - h} V{top + h}" stroke="#fff" stroke-width="3.4" stroke-linecap="round"/>'
    return rings + "".join(out) + beam


def cover() -> str:
    rng = random.Random(7)
    bubbles = "".join(bubble(rng.uniform(20, 830), rng.uniform(330, 860), rng.choice((9, 12, 17, 25, 36, 50))) for _ in range(19))
    icon = ICON.as_uri()
    return (f'<svg class="art" viewBox="0 0 {W} {H}" preserveAspectRatio="none">{DEFS}<rect width="{W}" height="{H}" fill="url(#sky)"/>'
            f'<circle cx="600" cy="470" r="470" fill="url(#sun)"/>{ribbons(430, 30)}{ribbons(620, -40)}'
            f'<path d="M0 862 C 170 780 330 900 520 832 S 760 770 {W} 822 V{H} H0Z" fill="url(#hill2)"/>'
            f'{tower(610, 452, 880)}{bubbles}'
            f'<path d="M0 942 C 240 822 430 962 640 882 S 800 872 {W} 902 V{H} H0Z" fill="url(#hill3)"/>'
            f'<path d="M0 942 C 240 822 430 962 640 882 S 800 872 {W} 902" fill="none" stroke="#fbffe0" stroke-width="3.4" opacity=".85"/>'
            f'{grass(rng, 1040, 190, 74)}'
            # the program's icon as a glass tile, standing on its reflection
            f'<g><rect x="118" y="542" width="236" height="236" rx="50" fill="#fff" opacity=".55"/><rect x="126" y="550" width="220" height="220" rx="43" fill="#003198"/>'
            f'<clipPath id="tile"><rect x="132" y="556" width="208" height="208" rx="38"/></clipPath>'
            f'<image href="{icon}" x="132" y="556" width="208" height="208" clip-path="url(#tile)" style="image-rendering: pixelated"/>'
            f'<path d="M132 594 a38 38 0 0 1 38 -38 h132 a38 38 0 0 1 38 38 v40 C 270 668 200 668 132 640 Z" fill="#fff" opacity=".25"/>'
            f'<rect x="126" y="550" width="220" height="220" rx="43" fill="none" stroke="#fff" stroke-width="3" opacity=".9"/></g></svg>')


def box(x: float, y: float, w: float, h: float, fill: str, text: str, small: str = "", ink: str = "#fff") -> str:
    ty = y + h / 2 + (5 if not small else -2)
    out = (f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{min(h / 2, 16)}" fill="url(#{fill})" stroke="#fff" stroke-width="1.6"/>'
           f'<rect x="{x - 1}" y="{y - 1}" width="{w + 2}" height="{h + 2}" rx="{min(h / 2, 16) + 1}" fill="none" stroke="#0a4b98" stroke-opacity=".4"/>'
           f'<text x="{x + w / 2}" y="{ty:.1f}" text-anchor="middle" font-size="15" font-weight="700" fill="{ink}">{text}</text>')
    return out + (f'<text x="{x + w / 2}" y="{ty + 17:.1f}" text-anchor="middle" font-size="11.5" fill="{ink}">{small}</text>' if small else "")


def drawing(height: int, body: str) -> str:
    return f'<svg viewBox="0 0 690 {height}" style="display:block;width:100%;margin:.07in 0" font-family="Segoe UI, sans-serif">{DEFS}{body}</svg>'


def path(kind: str) -> str:
    modem = "Your TNC" if kind == "pk" else "Your modem"
    names = "PK-232 or PK-900" if kind == "pk" else "PTC or P4dragon"
    link = '<path d="M{a} 40 H{b}" stroke="#0b63c4" stroke-width="3" marker-start="url(#tip)" marker-end="url(#tip)"/><text x="{m}" y="30" text-anchor="middle" font-size="11.5" fill="#12314f">{t}</text>'
    waves = "".join(f'<path d="M{582 + i * 13} {40 - 9 - i * 7} q{8 + i * 3} {9 + i * 7} 0 {18 + i * 14}" fill="none" stroke="#16a5ea" stroke-width="3.4" stroke-linecap="round" opacity="{1 - i * .17:.2f}"/>' for i in range(4))
    return drawing(82, box(2, 12, 136, 56, "gelG", "PactorRATT", "on your PC", INK["gelG"]) + link.format(a=146, b=202, m=174, t="COM") + box(210, 12, 146, 56, "gel", modem, names)
                   + link.format(a=364, b=432, m=398, t="audio, PTT") + box(440, 12, 126, 56, "gelW", "Your radio", "SSB, on HF", "#12314f") + waves
                   + '<text x="664" y="45" text-anchor="middle" font-size="12.5" font-weight="700" fill="#07419b">On air</text>')


def turns() -> str:
    return drawing(92, box(2, 16, 214, 60, "gelG", "ISS", "Information Sending Station", INK["gelG"]) + box(474, 16, 214, 60, "gelW", "IRS", "Information Receiving Station", "#12314f")
                   + '<path d="M226 34 H462" stroke="#3f9b2f" stroke-width="3.4" marker-end="url(#tip)"/><text x="344" y="26" text-anchor="middle" font-size="12.5" fill="#12314f">your text</text>'
                   + '<path d="M462 58 H226" stroke="#0b63c4" stroke-width="2.4" stroke-dasharray="5 5" marker-end="url(#tip)"/><text x="344" y="76" text-anchor="middle" font-size="12.5" fill="#12314f">“got it” or “again, please”</text>')


def steps_row(items: list[tuple[str, str, str]], ink: dict[str, str]) -> str:
    n = len(items)
    gap, width = 24, (690 - 4 - 24 * (n - 1)) / n
    out = []
    for i, (fill, text, small) in enumerate(items):
        x = 2 + i * (width + gap)
        out.append(box(round(x, 1), 6, round(width, 1), 56, fill, text, small, ink.get(fill, "#fff")))
        if i < n - 1:
            out.append(f'<path d="M{x + width + 4:.1f} 34 H{x + width + gap - 3:.1f}" stroke="#0b63c4" stroke-width="3" marker-end="url(#tip)"/>')
    return drawing(68, "".join(out))


def connect(kind: str) -> str:
    return steps_row([("gelW", "Find", "is it the right one?"), ("gelO", "Back up", "its own settings"), ("gel", "Set up", "callsign, Pactor"), ("gelG", "Ready", "listens and waits")], INK)


def minute(kind: str) -> str:
    return steps_row([("gelW", "Connect", "TNC → Connect"), ("gel", "Listen", "is it clear?"), ("gelO", "Call", "CQ or Begin ARQ"), ("gelG", "Chat", "Enter, then CHO"), ("gelW", "Goodbye", "Disc. when finished")], INK)


# Where the numbered pins go on the pictures, in percent of their width and height.
PINS = {
    "fec": {"pk": [(62, 12), (62, 50), (62, 33), (6.2, 77.6), (14.2, 77.6), (45, 71.5)],
            "scs": [(62, 12), (62, 50), (62, 33), (6.2, 77.6), (14.2, 77.6), (53, 71.5)]},
    "arq": {"pk": [(2.4, 101.2), (9.2, 101.2), (22.8, 68), (58.1, 68), (71.9, 68)],
            "scs": [(2.4, 101.2), (9.2, 101.2), (22.8, 68), (58.1, 68), (71.9, 68)]},
}


def pins(name: str, kind: str) -> str:
    return "".join(f'<span class="pin" style="left:{x}%;top:{y}%">{i}</span>' for i, (x, y) in enumerate(PINS[name][kind], 1))


def version() -> str:
    return re.search(r"^pactorrattVersion=(\S+)", (ROOT / "version.properties").read_text(encoding="utf-8"), re.M)[1]


def page_for(kind: str) -> str:
    text = re.sub(r"<!--.*?-->", "", (HERE / "quickstart.html").read_text(encoding="utf-8"), flags=re.S)
    other = "scs" if kind == "pk" else "pk"
    text = re.sub(rf"\[\[{other}\]\].*?\[\[/{other}\]\]", "", text, flags=re.S)
    text = text.replace(f"[[{kind}]]", "").replace(f"[[/{kind}]]", "")
    art = {"cover": cover, "sky1": lambda: page_art(0), "sky2": lambda: page_art(1), "sky3": lambda: page_art(2),
           "path": lambda: path(kind), "turns": turns, "connect": lambda: connect(kind), "minute": lambda: minute(kind)}
    text = re.sub(r"\{\{art:(\w+)}}", lambda m: art[m[1]](), text)
    text = re.sub(r"\{\{pins:(\w+)}}", lambda m: pins(m[1], kind), text)
    # The cover has no number. A page can be in only one of the guides.
    numbers = iter(range(2, 100))
    text = re.sub(r"\{\{page}}", lambda m: str(next(numbers)), text)
    text = text.replace("{{version}}", version()).replace("{{kind}}", kind)
    if left := re.search(r"\{\{.*?}}|\[\[.*?]]", text):
        sys.exit(f"Not filled in: {left[0]}")
    names = {"pk": "PK-232 and PK-900", "scs": "SCS PTC and P4dragon"}
    return (f'<!doctype html><html lang="en"><head><meta charset="utf-8"><title>PactorRATT quick start: {names[kind]}</title>'
            f'<link rel="stylesheet" href="{(HERE / "aero.css").as_uri()}"><base href="{HERE.as_uri()}/"></head><body>{text}</body></html>')


def main() -> None:
    chrome = next((c for c in CHROMES if c.exists()), None) or sys.exit("Google Chrome is needed, and wasn't found.")
    for kind, name in (("pk", "PK"), ("scs", "SCS")):
        out = HERE.parent / f"PactorRATT_Quickstart_{name}.pdf"
        work = Path(tempfile.mkdtemp(prefix="aero-"))
        try:
            page = work / "page.html"
            page.write_text(page_for(kind), encoding="utf-8")
            made = work / "made.pdf"
            subprocess.run([str(chrome), "--headless=new", "--disable-gpu", "--no-first-run", "--allow-file-access-from-files",
                            f"--user-data-dir={work / 'profile'}", "--no-pdf-header-footer", f"--print-to-pdf={made}", page.as_uri()],
                           check=True, timeout=120, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            shutil.copyfile(made, out)
            print(f"{out.name}: {out.stat().st_size // 1024} KB")
        finally:
            shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
