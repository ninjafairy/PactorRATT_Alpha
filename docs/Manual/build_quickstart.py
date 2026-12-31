#!/usr/bin/env python3
"""Build PactorRATT_Quickstart.pdf from PactorRATT_Quickstart.md.

Writes only under docs/Manual. Refuses to overwrite the operator manual,
its build script, or assets/cover-mark.png and assets/signal-path.png.
Python packages install into docs/Manual/.vendor when they are missing.
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
from pathlib import Path


HERE = Path(__file__).resolve().parent
VENDOR = HERE / ".vendor"
SOURCE = HERE / "PactorRATT_Quickstart.md"
PDF_PATH = HERE / "PactorRATT_Quickstart.pdf"
ASSETS = HERE / "assets"
VERSION_FILE = HERE.parent.parent / "version.properties"

PROTECTED = {
    (HERE / "PactorRATT_Operator_Manual.pdf").resolve(),
    (HERE / "PactorRATT_Operator_Manual.md").resolve(),
    (HERE / "build_manual.py").resolve(),
    (HERE / "How_to_regenerate.md").resolve(),
    (ASSETS / "cover-mark.png").resolve(),
    (ASSETS / "signal-path.png").resolve(),
}

QUICKSTART_FIGURES = (
    "quickstart-mark.png",
    "quickstart-signal-path.png",
    "quickstart-fec-steps.png",
    "quickstart-arq-steps.png",
)


def assert_safe(path: Path) -> Path:
    resolved = path.resolve()
    root = HERE.resolve()
    if resolved != root and root not in resolved.parents:
        raise SystemExit(f"Refusing to write outside docs/Manual: {resolved}")
    if resolved in PROTECTED:
        raise SystemExit(f"Refusing to overwrite protected file: {resolved.name}")
    return resolved


def bootstrap() -> None:
    if (VENDOR / "reportlab" / "__init__.py").exists() and (
        VENDOR / "PIL" / "__init__.py"
    ).exists() and (VENDOR / "pypdf" / "__init__.py").exists() and (
        VENDOR / "pypdfium2" / "__init__.py"
    ).exists():
        sys.path.insert(0, str(VENDOR))
        return
    VENDOR.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    env["PIP_NO_CACHE_DIR"] = "1"
    env["PIP_DISABLE_PIP_VERSION_CHECK"] = "1"
    subprocess.check_call(
        [
            sys.executable,
            "-m",
            "pip",
            "install",
            "--target",
            str(VENDOR),
            "reportlab",
            "pillow",
            "pypdf",
            "pypdfium2",
        ],
        env=env,
    )
    sys.path.insert(0, str(VENDOR))


bootstrap()

from reportlab.lib.colors import HexColor, white  # noqa: E402
from reportlab.lib.pagesizes import letter  # noqa: E402
from reportlab.lib.styles import ParagraphStyle  # noqa: E402
from reportlab.pdfbase import pdfmetrics  # noqa: E402
from reportlab.pdfbase.ttfonts import TTFont  # noqa: E402
from reportlab.platypus import (  # noqa: E402
    BaseDocTemplate,
    CondPageBreak,
    Frame,
    KeepTogether,
    NextPageTemplate,
    PageBreak,
    PageTemplate,
    Paragraph,
    Spacer,
    Table,
    TableStyle,
)
from reportlab.platypus.tableofcontents import TableOfContents  # noqa: E402
from reportlab.platypus.doctemplate import IndexingFlowable  # noqa: E402
from reportlab.platypus.flowables import Flowable  # noqa: E402
from PIL import Image as PILImage  # noqa: E402
from PIL import ImageDraw, ImageFont  # noqa: E402

NAVY = HexColor("#1B3A4B")
SLATE = HexColor("#3E5160")
SLATE_SOFT = HexColor("#5C6E7C")
INK = HexColor("#1C242B")
AMBER = HexColor("#A15C12")
AMBER_DEEP = HexColor("#8A4E10")
WARN_BG = HexColor("#FBF4EA")
NOTE_BG = HexColor("#F3F6F8")
ROW = HexColor("#F4F7F9")
HAIR = HexColor("#D5DEE6")
RULE = HexColor("#C5D0D8")

PAGE_W, PAGE_H = letter
LEFT = 58
RIGHT = 58
FRAME_BOTTOM = 56
FRAME_TOP = 64
FRAME_W = PAGE_W - LEFT - RIGHT
FRAME_H = PAGE_H - FRAME_TOP - FRAME_BOTTOM

F = {}


def register_fonts() -> None:
    windir = os.environ.get("WINDIR", r"C:\Windows")
    folder = Path(windir) / "Fonts"

    def reg(name: str, filename: str) -> bool:
        path = folder / filename
        if not path.exists():
            return False
        pdfmetrics.registerFont(TTFont(name, str(path)))
        return True

    ok = all(
        [
            reg("Georgia", "georgia.ttf"),
            reg("Georgia-Bold", "georgiab.ttf"),
            reg("Georgia-Italic", "georgiai.ttf"),
            reg("Georgia-BoldItalic", "georgiaz.ttf"),
            reg("Segoe", "segoeui.ttf"),
            reg("Segoe-Bold", "segoeuib.ttf"),
            reg("Segoe-Italic", "segoeuii.ttf"),
            reg("Segoe-BoldItalic", "segoeuiz.ttf"),
            reg("Consolas", "consola.ttf"),
            reg("Consolas-Bold", "consolab.ttf"),
        ]
    )
    if ok:
        pdfmetrics.registerFontFamily(
            "Georgia",
            normal="Georgia",
            bold="Georgia-Bold",
            italic="Georgia-Italic",
            boldItalic="Georgia-BoldItalic",
        )
        pdfmetrics.registerFontFamily(
            "Segoe",
            normal="Segoe",
            bold="Segoe-Bold",
            italic="Segoe-Italic",
            boldItalic="Segoe-BoldItalic",
        )
        pdfmetrics.registerFontFamily(
            "Consolas",
            normal="Consolas",
            bold="Consolas-Bold",
            italic="Consolas",
            boldItalic="Consolas-Bold",
        )
        F.update(
            body="Georgia",
            body_b="Georgia-Bold",
            body_i="Georgia-Italic",
            sans="Segoe",
            sans_b="Segoe-Bold",
            sans_i="Segoe-Italic",
            mono="Consolas",
            mono_b="Consolas-Bold",
        )
    else:
        F.update(
            body="Times-Roman",
            body_b="Times-Bold",
            body_i="Times-Italic",
            sans="Helvetica",
            sans_b="Helvetica-Bold",
            sans_i="Helvetica-Oblique",
            mono="Courier",
            mono_b="Courier-Bold",
        )


def read_display_version() -> str:
    """Same rule as BuildInfo.shownForm: experimental id, else version, else dev."""
    if not VERSION_FILE.is_file():
        return "dev"
    version = ""
    experimental = ""
    for line in VERSION_FILE.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#") or "=" not in stripped:
            continue
        key, val = stripped.split("=", 1)
        key = key.strip()
        val = val.strip()
        if key == "pactorrattVersion":
            version = val
        elif key == "experimentalId":
            experimental = val
    if experimental:
        return experimental
    if version:
        return version
    return "dev"


def _font(path: str, size: int):
    return ImageFont.truetype(path, size)


def _fit_font(path: str, text: str, max_w: int, start: int, minimum: int):
    size = start
    font = _font(path, size)
    while size > minimum:
        bbox = font.getbbox(text)
        if bbox[2] - bbox[0] <= max_w:
            return font
        size -= 1
        font = _font(path, size)
    return font


def _draw_centered(pen, text: str, font, cx: float, cy: float, fill) -> None:
    bbox = font.getbbox(text)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    pen.text((cx - tw / 2 - bbox[0], cy - th / 2 - bbox[1]), text, font=font, fill=fill)


def generate_assets() -> None:
    ASSETS.mkdir(parents=True, exist_ok=True)
    fonts = Path(os.environ.get("WINDIR", r"C:\Windows")) / "Fonts"
    serif = str(fonts / "georgiab.ttf")
    sans = str(fonts / "segoeui.ttf")
    sans_b = str(fonts / "segoeuib.ttf")
    navy = (27, 58, 75)
    amber = (161, 92, 18)
    slate = (62, 81, 96)
    ink = (28, 36, 43)
    paper = (255, 255, 255)
    wash = (244, 247, 249)
    warm = (251, 244, 234)
    pale = (213, 222, 230)

    side = 800
    mark = PILImage.new("RGB", (side, side), navy)
    pen = ImageDraw.Draw(mark)
    pen.rectangle([46, 46, side - 47, side - 47], outline=(255, 255, 255), width=12)
    pen.rectangle([78, 78, side - 79, side - 79], outline=amber, width=4)
    word = _fit_font(serif, "PtR", 520, 210, 120)
    qs = _fit_font(sans_b, "QS", 220, 78, 48)
    _draw_centered(pen, "PtR", word, side / 2, side / 2 - 36, (255, 255, 255))
    pen.rectangle([side / 2 - 92, side / 2 + 78, side / 2 + 92, side / 2 + 90], fill=amber)
    _draw_centered(pen, "QS", qs, side / 2, side / 2 + 148, amber)
    save_figure(ASSETS / "quickstart-mark.png", mark)

    draw_path_strip(
        ASSETS / "quickstart-signal-path.png",
        [
            ("Operator", "You", False),
            ("PactorRATT", "The program", False),
            ("PK-232", "The modem", False),
            ("Radio", "On the air", True),
        ],
        ["uses", "COM port", "keys"],
        serif,
        sans,
        sans_b,
        navy,
        amber,
        slate,
        paper,
        wash,
        warm,
    )
    draw_path_strip(
        ASSETS / "quickstart-fec-steps.png",
        [
            ("Connect", "To the modem", False),
            ("Monitor (FEC)", "Open the window", False),
            ("Compose", "Type your text", False),
            ("Send FEC", "On the air", True),
        ],
        None,
        serif,
        sans,
        sans_b,
        navy,
        amber,
        slate,
        paper,
        wash,
        warm,
    )
    draw_path_strip(
        ASSETS / "quickstart-arq-steps.png",
        [
            ("Callsign", "Other station", False),
            ("Call (ARQ)", "Place the call", False),
            ("Connected", "Link is up", False),
            ("IRS / ISS", "Receive or send", False),
            ("Changeover", "or disconnect", True),
        ],
        None,
        serif,
        sans,
        sans_b,
        navy,
        amber,
        slate,
        paper,
        wash,
        warm,
    )
    # pale/ink kept for a consistent palette call; boxes use navy, wash, and amber.
    del pale, ink


def save_figure(path: Path, image: PILImage.Image) -> None:
    if path.name not in QUICKSTART_FIGURES:
        raise SystemExit(f"Refusing to write unexpected figure: {path.name}")
    assert_safe(path)
    image.save(path, "PNG")


def draw_path_strip(
    path: Path,
    steps: list[tuple[str, str, bool]],
    arrow_labels: list[str] | None,
    serif: str,
    sans: str,
    sans_b: str,
    navy,
    amber,
    slate,
    paper,
    wash,
    warm,
) -> None:
    n = len(steps)
    width, height = 2100, 460
    fig = PILImage.new("RGB", (width, height), paper)
    pen = ImageDraw.Draw(fig)
    margin = 28
    gap = 78 if n <= 4 else 58
    box_w = (width - margin * 2 - gap * (n - 1)) // n
    box_h = 300
    box_y = 48
    boxes = []
    for i in range(n):
        x = margin + i * (box_w + gap)
        boxes.append((x, box_y, x + box_w, box_y + box_h))
    for i, box in enumerate(boxes):
        title, subtitle, accent = steps[i]
        x0, y0, x1, y1 = box
        pen.rectangle(
            [x0, y0, x1, y1],
            fill=warm if accent else wash,
            outline=amber if accent else navy,
            width=7 if accent else 5,
        )
        title_font = _fit_font(serif, title, box_w - 28, 54, 28)
        sub_font = _fit_font(sans, subtitle, box_w - 28, 32, 20)
        tb = title_font.getbbox(title)
        sb = sub_font.getbbox(subtitle)
        th, sh = tb[3] - tb[1], sb[3] - sb[1]
        block = th + 16 + sh
        y = (y0 + y1) / 2 - block / 2
        _draw_centered(pen, title, title_font, (x0 + x1) / 2, y + th / 2, navy)
        _draw_centered(
            pen, subtitle, sub_font, (x0 + x1) / 2, y + th + 16 + sh / 2, slate
        )
    for i in range(n - 1):
        x1 = boxes[i][2]
        x2 = boxes[i + 1][0]
        y = box_y + box_h / 2
        pen.line((x1 + 10, y, x2 - 22, y), fill=navy, width=5)
        pen.polygon(
            [(x2 - 8, y), (x2 - 24, y - 9), (x2 - 24, y + 9)],
            fill=navy,
        )
    if arrow_labels:
        # Under the row. A label wider than the arrow gap must not enter a box.
        label_font = _font(sans_b, 34)
        sample = label_font.getbbox("COM port")
        label_h = sample[3] - sample[1]
        label_cy = box_y + box_h + 18 + label_h / 2
        for i, label in enumerate(arrow_labels):
            cx = (boxes[i][2] + boxes[i + 1][0]) / 2
            _draw_centered(pen, label, label_font, cx, label_cy, navy)
    save_figure(path, fig)


def escape(text: str) -> str:
    return (
        text.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    )


def inline(text: str, mono_size: float = 9) -> str:
    # Georgia has no arrow glyph; Segoe does. A missing glyph draws as a black box.
    # Backslash is an XML numeric entity so a Windows path stays a single slash.
    escaped = escape(text).replace("\\", "&#92;")
    escaped = escaped.replace("→", f'<font face="{F["sans"]}">→</font>')
    escaped = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", escaped)
    mono = F["mono"]

    def code(match: re.Match) -> str:
        return f'<font face="{mono}" size="{mono_size}">{match.group(1)}</font>'

    return re.sub(r"`([^`]+)`", code, escaped)


def make_styles() -> dict:
    return {
        "body": ParagraphStyle(
            "Body",
            fontName=F["body"],
            fontSize=10.5,
            leading=14.2,
            textColor=INK,
            spaceAfter=8,
        ),
        "h1": ParagraphStyle(
            "H1",
            fontName=F["sans_b"],
            fontSize=15,
            leading=18,
            textColor=NAVY,
            spaceBefore=2,
            spaceAfter=1,
        ),
        "h2": ParagraphStyle(
            "H2",
            fontName=F["sans_b"],
            fontSize=12,
            leading=15,
            textColor=NAVY,
            spaceBefore=8,
            spaceAfter=3,
        ),
        "bullet": ParagraphStyle(
            "Bullet",
            fontName=F["sans_b"],
            fontSize=10.5,
            leading=14.2,
            textColor=NAVY,
        ),
        "caption": ParagraphStyle(
            "Caption",
            fontName=F["sans"],
            fontSize=8.5,
            leading=11,
            textColor=SLATE,
            spaceBefore=1,
        ),
        "code": ParagraphStyle(
            "Code",
            fontName=F["mono"],
            fontSize=8.5,
            leading=11.5,
            textColor=INK,
        ),
        "call_label": ParagraphStyle(
            "CallLabel",
            fontName=F["sans_b"],
            fontSize=8.5,
            leading=11,
            textColor=AMBER_DEEP,
            spaceAfter=3,
        ),
        "note_label": ParagraphStyle(
            "NoteLabel",
            fontName=F["sans_b"],
            fontSize=8.5,
            leading=11,
            textColor=NAVY,
            spaceAfter=3,
        ),
        "call_body": ParagraphStyle(
            "CallBody",
            fontName=F["body"],
            fontSize=10,
            leading=13.2,
            textColor=INK,
            spaceAfter=4,
        ),
        "toc1": ParagraphStyle(
            "Toc1",
            fontName=F["sans"],
            fontSize=11,
            leading=16,
            textColor=NAVY,
            leftIndent=0,
        ),
        "contents": ParagraphStyle(
            "ContentsTitle",
            fontName=F["sans_b"],
            fontSize=18,
            leading=22,
            textColor=NAVY,
            spaceAfter=2,
        ),
        "cover_intro": ParagraphStyle(
            "CoverIntro",
            fontName=F["body"],
            fontSize=11,
            leading=15,
            textColor=INK,
        ),
        "cover_label": ParagraphStyle(
            "CoverLabel",
            fontName=F["sans_b"],
            fontSize=8.5,
            leading=11,
            textColor=SLATE_SOFT,
            tracking=0.6,
        ),
        "cover_key": ParagraphStyle(
            "CoverKey",
            fontName=F["sans_b"],
            fontSize=9.5,
            leading=12.5,
            textColor=NAVY,
        ),
        "cover_val": ParagraphStyle(
            "CoverVal",
            fontName=F["sans"],
            fontSize=9.5,
            leading=12.5,
            textColor=INK,
        ),
        "cover_warn": ParagraphStyle(
            "CoverWarn",
            fontName=F["sans"],
            fontSize=10.5,
            leading=14,
            textColor=INK,
        ),
        "cover_path": ParagraphStyle(
            "CoverPath",
            fontName=F["sans"],
            fontSize=10,
            leading=14,
            textColor=INK,
        ),
    }


class Heading(Paragraph):
    def __init__(self, text: str, style, level: int, key: str):
        super().__init__(inline(text), style)
        self.level = level
        self.key = key
        self.outline = text
        self.header = text
        self.toc_text = escape(text)
        self.keepWithNext = True


class AccentRule(Flowable):
    def __init__(self):
        super().__init__()
        self.keepWithNext = True

    def wrap(self, aw, ah):
        self.width = aw
        return aw, 10

    def draw(self):
        self.canv.setStrokeColor(AMBER)
        self.canv.setLineWidth(2.2)
        self.canv.line(0, 4, 42, 4)


class Figure(Flowable):
    def __init__(self, path: Path, caption: str, max_width: float, styles):
        super().__init__()
        if path.name in {"cover-mark.png", "signal-path.png"}:
            raise SystemExit(f"Refusing to embed operator-manual figure {path.name}")
        if not path.name.startswith("quickstart-"):
            raise SystemExit(f"Quickstart figures must be named quickstart-*: {path.name}")
        self.path = str(path)
        self.caption = caption
        self.max_width = max_width
        self.styles = styles

    def wrap(self, aw, ah):
        with PILImage.open(self.path) as im:
            iw, ih = im.size
        w = min(self.max_width, aw)
        h = w * ih / float(iw)
        cap = Paragraph(inline(self.caption, 8.5), self.styles["caption"])
        _cw, ch = cap.wrap(w, 200)
        self._w = w
        self._h = h
        self._cap = cap
        self._ch = ch
        self.width = w
        self.height = h + 3 + ch
        return self.width, self.height

    def draw(self):
        self.canv.drawImage(
            self.path, 0, self._ch + 3, width=self._w, height=self._h, mask="auto"
        )
        self._cap.drawOn(self.canv, 0, 0)

    def split(self, aw, ah):
        return []


class QuickstartTOC(TableOfContents):
    def wrap(self, availWidth, availHeight):
        from ast import literal_eval
        from reportlab.platypus.paragraph import Paragraph as RLParagraph
        from reportlab.platypus.tableofcontents import drawPageNumbers

        entries = self._lastEntries or [(0, "Contents", 0, None)]

        def draw_end(canvas, kind, label):
            label = label.split(",")
            page, level, key = int(label[0]), int(label[1]), literal_eval(label[2])
            style = self.getLevelStyle(level)
            dot = " . " if self.dotsMinLevel >= 0 and level >= self.dotsMinLevel else ""
            drawPageNumbers(canvas, style, [(page, key)], availWidth, availHeight, dot)

        self.canv.setNamedCB("drawTOCEntryEnd", draw_end)
        table_data = []
        for level, text, page_num, key in entries:
            style = self.getLevelStyle(level)
            if key:
                text = f'<a href="#{key}" color="#1B3A4B" underline="no">{text}</a>'
                key_val = repr(key).replace(",", "\\x2c")
            else:
                key_val = None
            para = RLParagraph(
                f'{text}<onDraw name="drawTOCEntryEnd" label="{page_num},{level},{key_val}"/>',
                style,
            )
            table_data.append([para])
        self._table = Table(table_data, colWidths=(availWidth,))
        self._table.setStyle(
            TableStyle(
                [
                    ("LEFTPADDING", (0, 0), (-1, -1), 0),
                    ("RIGHTPADDING", (0, 0), (-1, -1), 0),
                    ("TOPPADDING", (0, 0), (-1, -1), 2),
                    ("BOTTOMPADDING", (0, 0), (-1, -1), 2),
                    ("LINEBELOW", (0, 0), (-1, -2), 0.3, HAIR),
                    ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
                ]
            )
        )
        self.width, self.height = self._table.wrapOn(self.canv, availWidth, availHeight)
        return self.width, self.height


class SectionSync(IndexingFlowable):
    def __init__(self, doc_holder: dict):
        super().__init__()
        self.doc_holder = doc_holder
        self._prev = None
        self._ok = False

    def wrap(self, aw, ah):
        return 0, 0

    def draw(self):
        return

    def isSatisfied(self):
        return self._ok

    def afterBuild(self):
        doc = self.doc_holder["doc"]
        log = list(doc.section_log)
        self._ok = self._prev is not None and log == self._prev
        self._prev = log
        doc.frozen_log = list(log)


class QuickstartDoc(BaseDocTemplate):
    def __init__(self, filename, **kwargs):
        super().__init__(filename, **kwargs)
        self.section_log = []
        self.frozen_log = []

    def handle_documentBegin(self):
        self.section_log = []
        super().handle_documentBegin()

    def afterFlowable(self, flowable):
        if not isinstance(flowable, Heading):
            return
        self.canv.bookmarkPage(flowable.key)
        if flowable.level == 0:
            self.canv.addOutlineEntry(flowable.outline, flowable.key, level=0, closed=0)
            self.section_log.append((int(self.page), flowable.header))
            self.notify(
                "TOCEntry",
                (0, flowable.toc_text, int(self.page), flowable.key),
            )


def make_list(items: list[str], ordered: bool, styles, width: float):
    rows = []
    gutter = 22 if ordered else 16
    for index, item in enumerate(items, 1):
        mark = f"{index}." if ordered else "•"
        rows.append(
            [
                Paragraph(mark, styles["bullet"]),
                Paragraph(inline(item), styles["body"]),
            ]
        )
    table = Table(rows, colWidths=[gutter, width - gutter])
    table.setStyle(
        TableStyle(
            [
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("LEFTPADDING", (0, 0), (-1, -1), 0),
                ("RIGHTPADDING", (0, 0), (0, -1), 4),
                ("RIGHTPADDING", (1, 0), (1, -1), 0),
                ("TOPPADDING", (0, 0), (-1, -1), 1),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 1),
            ]
        )
    )
    table.spaceBefore = 1
    table.spaceAfter = 8
    return table


def make_callout(kind: str, title: str, paragraphs: list[str], width: float, styles):
    if kind == "warning":
        bar, bg, label_style, label = AMBER, WARN_BG, styles["call_label"], "WARNING"
    else:
        bar, bg, label_style, label = NAVY, NOTE_BG, styles["note_label"], "NOTE"
    head = label if not title else f"{label}  —  {title}"
    blocks = [Paragraph(escape(head), label_style)]
    for para in paragraphs:
        blocks.append(Paragraph(inline(para), styles["call_body"]))
    if blocks:
        blocks[-1].spaceAfter = 0
    table = Table([["", blocks]], colWidths=[5, width - 5])
    table.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (0, 0), bar),
                ("BACKGROUND", (1, 0), (1, 0), bg),
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("LEFTPADDING", (0, 0), (0, 0), 0),
                ("RIGHTPADDING", (0, 0), (0, 0), 0),
                ("TOPPADDING", (0, 0), (0, 0), 0),
                ("BOTTOMPADDING", (0, 0), (0, 0), 0),
                ("LEFTPADDING", (1, 0), (1, 0), 10),
                ("RIGHTPADDING", (1, 0), (1, 0), 10),
                ("TOPPADDING", (1, 0), (1, 0), 7),
                ("BOTTOMPADDING", (1, 0), (1, 0), 8),
            ]
        )
    )
    table.spaceBefore = 4
    table.spaceAfter = 8
    return KeepTogether([table])


def make_code_block(lines: list[str], width: float, styles):
    blocks = []
    for line in lines:
        if line.strip() == "":
            blocks.append(Spacer(1, 6))
        else:
            blocks.append(Paragraph(inline(line, 8.5), styles["code"]))
    if not blocks:
        blocks.append(Paragraph(" ", styles["code"]))
    table = Table([[blocks]], colWidths=[width])
    table.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (-1, -1), ROW),
                ("LEFTPADDING", (0, 0), (-1, -1), 8),
                ("RIGHTPADDING", (0, 0), (-1, -1), 8),
                ("TOPPADDING", (0, 0), (-1, -1), 6),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 6),
                ("LINEBEFORE", (0, 0), (0, -1), 2.2, NAVY),
            ]
        )
    )
    table.spaceBefore = 2
    table.spaceAfter = 8
    return table


def parse_front_matter(text: str) -> tuple[dict, str]:
    if not text.startswith("---"):
        return {}, text
    end = text.find("\n---", 3)
    if end < 0:
        return {}, text
    raw = text[3:end]
    body = text[end + 4 :]
    meta = {}
    for line in raw.splitlines():
        if ":" not in line or line.strip().startswith("#"):
            continue
        key, val = line.split(":", 1)
        meta[key.strip()] = val.strip()
    return meta, body.lstrip("\n")


def parse_markdown(text: str, styles) -> list:
    lines = text.splitlines()
    flow = []
    i = 0
    chapter = 0
    while i < len(lines):
        stripped = lines[i].strip()
        if stripped == "":
            i += 1
            continue
        if stripped.startswith("# "):
            chapter += 1
            title = stripped[2:].strip()
            key = f"ch{chapter}"
            if chapter > 1:
                flow.append(CondPageBreak(130))
            flow.append(Heading(title, styles["h1"], 0, key))
            flow.append(AccentRule())
            i += 1
            continue
        if stripped.startswith("## "):
            title = stripped[3:].strip()
            key = f"sec{i}"
            flow.append(Heading(title, styles["h2"], 1, key))
            i += 1
            continue
        if stripped.startswith(":::"):
            kind_title = stripped[3:].strip()
            kind, _, title = kind_title.partition(" ")
            kind = kind.lower()
            i += 1
            paras = []
            buf = []
            while i < len(lines) and lines[i].strip() != ":::":
                if lines[i].strip() == "":
                    if buf:
                        paras.append(" ".join(buf))
                        buf = []
                else:
                    buf.append(lines[i].strip())
                i += 1
            if buf:
                paras.append(" ".join(buf))
            i += 1
            flow.append(make_callout(kind, title.strip(), paras, FRAME_W, styles))
            continue
        if stripped.startswith("```"):
            i += 1
            code = []
            while i < len(lines) and not lines[i].strip().startswith("```"):
                code.append(lines[i])
                i += 1
            i += 1
            flow.append(make_code_block(code, FRAME_W, styles))
            continue
        image = re.match(r"!\[([^\]]*)\]\(([^)]+)\)\s*$", stripped)
        if image:
            rel = image.group(2).strip()
            fig = (HERE / rel).resolve()
            flow.append(Figure(fig, image.group(1).strip(), FRAME_W, styles))
            i += 1
            continue
        if stripped.startswith("- "):
            items = []
            while i < len(lines) and lines[i].strip().startswith("- "):
                items.append(lines[i].strip()[2:].strip())
                i += 1
            flow.append(make_list(items, False, styles, FRAME_W))
            continue
        if re.match(r"\d+\.\s", stripped):
            items = []
            while i < len(lines) and re.match(r"\d+\.\s", lines[i].strip()):
                items.append(re.sub(r"^\d+\.\s+", "", lines[i].strip()))
                i += 1
            flow.append(make_list(items, True, styles, FRAME_W))
            continue
        para = [stripped]
        i += 1
        while i < len(lines):
            nxt = lines[i].strip()
            if nxt == "" or nxt.startswith(("#", "- ", ":::", "```", "![")) or re.match(
                r"\d+\.\s", nxt
            ):
                break
            para.append(nxt)
            i += 1
        if para[-1].endswith(":") and not (flow and isinstance(flow[-1], Heading)):
            # What it announces starts on the same page. A heading above has seen to that already.
            flow.append(CondPageBreak(60))
        flow.append(Paragraph(inline(" ".join(para)), styles["body"]))
    return flow


def draw_cover(c, doc, meta, version: str):
    c.saveState()
    c.setFillColor(NAVY)
    c.rect(0, 568, PAGE_W, PAGE_H - 568, fill=1, stroke=0)
    c.setFillColor(AMBER)
    c.rect(0, 562, PAGE_W, 6, fill=1, stroke=0)

    mark = str(ASSETS / "quickstart-mark.png")
    c.drawImage(mark, 56, 608, width=132, height=132, mask="auto")

    c.setFillColor(HexColor("#D5DEE6"))
    c.setFont(F["sans"], 9)
    c.drawString(208, 714, meta.get("product", "PactorRATT_Alpha"))
    c.setFillColor(white)
    c.setFont(F["sans_b"], 26)
    c.drawString(208, 682, "Quickstart Guide")
    c.setFillColor(HexColor("#E4EBF0"))
    c.setFont(F["sans"], 11)
    c.drawString(208, 660, "A standalone first session")
    c.setFillColor(HexColor("#E7B56A"))
    c.setFont(F["sans_b"], 12)
    c.drawString(208, 632, "Version  " + version)
    c.setFillColor(white)
    c.setFont(F["sans"], 11)
    c.drawString(208, 614, meta.get("date", "December 2026"))

    styles = doc.cover_styles
    intro = Paragraph(
        "For a licensed amateur who has not read the operator manual. "
        "Install the program, connect one PK-232, monitor and send FEC, "
        "keep the stations you call, and complete one ARQ contact.",
        styles["cover_intro"],
    )
    label = Paragraph("DOCUMENT", styles["cover_label"])

    version_note = version + ", or dev when the program is not running from a packaged jar"
    rows_src = [
        ("Document", "Quickstart Guide"),
        ("Software version", version_note),
        ("Date", meta.get("date", "December 2026")),
        ("Audience", meta.get("audience", "Licensed amateur operator")),
        ("Scope", meta.get("stand_alone", "Standalone first session")),
    ]
    data = [
        [
            Paragraph(escape(key), styles["cover_key"]),
            Paragraph(escape(val), styles["cover_val"]),
        ]
        for key, val in rows_src
    ]
    table = Table(data, colWidths=[118, FRAME_W - 118])
    table.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (-1, -1), white),
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("LEFTPADDING", (0, 0), (0, -1), 8),
                ("RIGHTPADDING", (0, 0), (0, -1), 8),
                ("LEFTPADDING", (1, 0), (1, -1), 8),
                ("RIGHTPADDING", (1, 0), (1, -1), 8),
                ("TOPPADDING", (0, 0), (-1, -1), 4),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
                ("LINEBELOW", (0, 0), (-1, -2), 0.3, HAIR),
                ("LINEABOVE", (0, 0), (-1, 0), 1.25, NAVY),
                ("LINEBELOW", (0, -1), (-1, -1), 1.25, NAVY),
                ("BACKGROUND", (0, 0), (0, -1), ROW),
            ]
        )
    )
    warn = Paragraph(
        "<b>Read “Before you key the radio” before you connect.</b> "
        "The PK-232 keys the transmitter. Do not leave it unattended.",
        styles["cover_warn"],
    )
    path_head = Paragraph("THIS SESSION", styles["cover_label"])
    path = Paragraph(
        "1 &nbsp;&nbsp; Before you key the radio<br/>"
        "2 &nbsp;&nbsp; Install Java and start the jar<br/>"
        "3 &nbsp;&nbsp; First connect<br/>"
        "4 &nbsp;&nbsp; FEC<br/>"
        "5 &nbsp;&nbsp; People you call<br/>"
        "6 &nbsp;&nbsp; An ARQ contact<br/>"
        "7 &nbsp;&nbsp; Leave the link and exit",
        styles["cover_path"],
    )

    _iw, intro_h = intro.wrap(FRAME_W, 140)
    _lw, label_h = label.wrap(FRAME_W, 30)
    _tw, table_h = table.wrap(FRAME_W, 400)
    _ww, wh = warn.wrap(FRAME_W - 22, 90)
    warn_h = wh + 14
    _hw, head_h = path_head.wrap(FRAME_W, 24)
    _pw, path_h = path.wrap(FRAME_W, 180)
    heights = [intro_h, label_h, table_h, warn_h, head_h, path_h]
    top = 536
    floor = 54
    slack = (top - floor) - sum(heights)
    gap = slack / 5 if slack > 0 else 8
    if gap < 8:
        gap = 8
    cursor = top
    intro.drawOn(c, LEFT, cursor - intro_h)
    cursor -= intro_h + gap
    label.drawOn(c, LEFT, cursor - label_h)
    cursor -= label_h + gap
    table.drawOn(c, LEFT, cursor - table_h)
    cursor -= table_h + gap
    warn_y = cursor - warn_h
    c.setFillColor(WARN_BG)
    c.roundRect(LEFT, warn_y, FRAME_W, warn_h, 2, fill=1, stroke=0)
    c.setFillColor(AMBER)
    c.rect(LEFT, warn_y, 5, warn_h, fill=1, stroke=0)
    warn.drawOn(c, LEFT + 14, warn_y + 7)
    cursor = warn_y - gap
    path_head.drawOn(c, LEFT, cursor - head_h)
    cursor -= head_h + min(gap, 12)
    path.drawOn(c, LEFT, cursor - path_h)

    c.setFillColor(SLATE)
    c.setFont(F["sans"], 8.5)
    c.drawString(LEFT, 32, "PactorRATT Quickstart Guide")
    c.setFillColor(NAVY)
    c.setFont(F["sans_b"], 9)
    c.drawRightString(PAGE_W - RIGHT, 32, "1")
    c.restoreState()


def draw_body(c, doc):
    c.saveState()
    section = "Contents"
    for page, name in doc.frozen_log:
        if page <= doc.page:
            section = name
        else:
            break
    c.setFillColor(NAVY)
    c.setFont(F["sans_b"], 8.5)
    c.drawString(LEFT, PAGE_H - 36, "PactorRATT")
    c.setFillColor(SLATE)
    c.setFont(F["sans"], 8.5)
    c.drawRightString(PAGE_W - RIGHT, PAGE_H - 36, section)
    c.setStrokeColor(NAVY)
    c.setLineWidth(0.9)
    c.line(LEFT, PAGE_H - 46, PAGE_W - RIGHT, PAGE_H - 46)
    c.setStrokeColor(AMBER)
    c.setLineWidth(2.4)
    c.line(LEFT, PAGE_H - 46, LEFT + 36, PAGE_H - 46)

    c.setStrokeColor(NAVY)
    c.setLineWidth(0.6)
    c.line(LEFT, 44, PAGE_W - RIGHT, 44)
    c.setFillColor(SLATE)
    c.setFont(F["sans"], 8.5)
    c.drawString(LEFT, 28, "Quickstart Guide  |  December 2026")
    c.setFillColor(NAVY)
    c.setFont(F["sans_b"], 9)
    c.drawRightString(PAGE_W - RIGHT, 28, str(doc.page))
    c.restoreState()


def check_text(path: Path, version: str) -> None:
    from pypdf import PdfReader

    reader = PdfReader(str(path))
    pages = len(reader.pages)
    parts = []
    for page in reader.pages:
        parts.append(page.extract_text() or "")
    blob = "\n".join(parts)
    required = [
        "Monitor (FEC)",
        "Call (ARQ)",
        "Buddies",
        "Modem → Connect",
        "File → Exit",
        "break my stuff",
        "Risk it for the Biscuit",
        "Disconnect when sent",
        "Contents",
        "Quickstart",
        version,
        "December 2026",
    ]
    missing = [item for item in required if item not in blob]
    print(f"Pages: {pages}")
    print(f"Characters extracted: {len(blob)}")
    print(f"Display version: {version}")
    if missing:
        print("MISSING: " + ", ".join(missing))
        raise SystemExit(1)
    if pages < 6 or pages > 10:
        print(f"WARNING: page count {pages} is outside 6-10")
        raise SystemExit(1)
    if "Contents" not in parts[0] and "Contents" not in (parts[1] if len(parts) > 1 else ""):
        print("WARNING: contents page not found near the front")
        raise SystemExit(1)
    print("Key strings present.")


def render_qa(path: Path) -> None:
    import pypdfium2 as pdfium

    out = assert_safe(HERE / "_qa")
    out.mkdir(parents=True, exist_ok=True)
    pdf = pdfium.PdfDocument(str(path))
    scale = 140 / 72
    print(f"Rendering {len(pdf)} pages to {out}")
    for index in range(len(pdf)):
        page = pdf[index]
        bitmap = page.render(scale=scale)
        image = bitmap.to_pil()
        dest = assert_safe(out / f"quickstart-page-{index + 1:02d}.png")
        image.save(dest)
        page.close()
    pdf.close()


def build(qa: bool = False) -> None:
    register_fonts()
    version = read_display_version()
    print(f"Building quickstart for {version}")
    generate_assets()
    styles = make_styles()
    raw = SOURCE.read_text(encoding="utf-8").replace("{{version}}", version)
    meta, body_text = parse_front_matter(raw)
    body = parse_markdown(body_text, styles)

    doc_holder = {}
    toc = QuickstartTOC()
    toc.levelStyles = [styles["toc1"]]
    toc.dotsMinLevel = 0
    sync = SectionSync(doc_holder)

    lead = Paragraph(
        "Seven short sections. One path, from installing the jar through a single ARQ contact. "
        "This guide stands alone.",
        styles["body"],
    )
    story = [
        NextPageTemplate("body"),
        PageBreak(),
        # Shows nothing. At the end it would get an empty page when the last one is full.
        sync,
        Paragraph("Contents", styles["contents"]),
        AccentRule(),
        Spacer(1, 6),
        lead,
        toc,
        Spacer(1, 8),
    ]
    story.extend(body)

    frame = Frame(
        LEFT,
        FRAME_BOTTOM,
        FRAME_W,
        FRAME_H,
        id="body",
        showBoundary=0,
        leftPadding=0,
        rightPadding=0,
        topPadding=0,
        bottomPadding=0,
    )
    cover_frame = Frame(0, 0, PAGE_W, PAGE_H, id="cover", showBoundary=0)
    assert_safe(PDF_PATH)
    doc = QuickstartDoc(
        str(PDF_PATH),
        pagesize=letter,
        title="PactorRATT Quickstart Guide",
        author="PactorRATT",
        subject="Standalone first session for PactorRATT_Alpha " + version,
    )
    doc.cover_styles = styles
    doc_holder["doc"] = doc
    doc.addPageTemplates(
        [
            PageTemplate(
                id="cover",
                frames=[cover_frame],
                onPage=lambda c, d: draw_cover(c, d, meta, version),
            ),
            PageTemplate(id="body", frames=[frame], onPage=draw_body),
        ]
    )
    doc.multiBuild(story)
    check_text(PDF_PATH, version)
    if qa:
        render_qa(PDF_PATH)


if __name__ == "__main__":
    build(qa="--qa" in sys.argv)
