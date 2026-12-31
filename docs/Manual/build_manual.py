#!/usr/bin/env python3
"""Build PactorRATT_Operator_Manual.pdf from the Markdown source in this folder.

Everything this script writes stays under docs/Manual. Python packages are
installed into docs/Manual/.vendor when they are missing. The rest of the
repository is not modified.
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
from pathlib import Path


HERE = Path(__file__).resolve().parent
VENDOR = HERE / ".vendor"
SOURCE = HERE / "PactorRATT_Operator_Manual.md"
PDF_PATH = HERE / "PactorRATT_Operator_Manual.pdf"
ASSETS = HERE / "assets"


def bootstrap() -> None:
    if (VENDOR / "reportlab" / "__init__.py").exists() and (
        VENDOR / "PIL" / "__init__.py"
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

from reportlab.lib.colors import Color, HexColor, white  # noqa: E402
from reportlab.lib.enums import TA_LEFT, TA_RIGHT  # noqa: E402
from reportlab.lib.pagesizes import letter  # noqa: E402
from reportlab.lib.styles import ParagraphStyle  # noqa: E402
from reportlab.lib.units import inch  # noqa: E402
from reportlab.pdfbase import pdfmetrics  # noqa: E402
from reportlab.pdfbase.ttfonts import TTFont  # noqa: E402
from reportlab.pdfgen import canvas as pdfcanvas  # noqa: E402
from reportlab.platypus import (  # noqa: E402
    BaseDocTemplate,
    CondPageBreak,
    Frame,
    FrameBreak,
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
DIALOG_BG = HexColor("#F7F8F9")
ROW = HexColor("#F4F7F9")
HAIR = HexColor("#D5DEE6")
CODE_BG = HexColor("#F4F7F9")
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
            reg("Consolas-Italic", "consolai.ttf"),
            reg("Consolas-BoldItalic", "consolaz.ttf"),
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
            italic="Consolas-Italic",
            boldItalic="Consolas-BoldItalic",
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


def _font(path: str, size: int):
    return ImageFont.truetype(path, size)


def _fit_font(path: str, text: str, max_w: int, start: int, minimum: int):
    size = start
    font = _font(path, size)
    while size > minimum:
        bbox = font.getbbox(text)
        if bbox[2] - bbox[0] <= max_w:
            return font
        size -= 2
        font = _font(path, size)
    return font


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

    # Cover mark: navy field, white rule, white wordmark. Sits in the cover band.
    side = 800
    mark = PILImage.new("RGB", (side, side), navy)
    draw = ImageDraw.Draw(mark)
    inset = 54
    draw.rectangle([inset, inset, side - inset - 1, side - inset - 1], outline=(255, 255, 255), width=10)
    inset2 = 86
    draw.rectangle(
        [inset2, inset2, side - inset2 - 1, side - inset2 - 1],
        outline=(213, 222, 230),
        width=3,
    )
    cx = side // 2
    draw.rectangle([cx - 36, inset2 - 8, cx + 36, inset2 + 12], fill=amber)
    word = _fit_font(serif, "PtR", 520, 230, 120)
    bbox = word.getbbox("PtR")
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    draw.text(
        ((side - tw) / 2 - bbox[0], (side - th) / 2 - bbox[1] - 18),
        "PtR",
        font=word,
        fill=(255, 255, 255),
    )
    draw.rectangle([cx - 108, side // 2 + 108, cx + 108, side // 2 + 122], fill=amber)
    mark.save(ASSETS / "cover-mark.png", "PNG")

    # Signal path. Print-like boxes, no gradients.
    width, height = 2200, 520
    fig = PILImage.new("RGB", (width, height), paper)
    pen = ImageDraw.Draw(fig)
    titles = ["Operator", "PactorRATT", "Modem", "Radio"]
    subtitles = ["Types and reads", "The terminal", "Host Mode", "On the air"]
    arrows = ["operates", "COM port", "keys"]
    margin = 56
    gap = 140
    box_w = (width - margin * 2 - gap * 3) // 4
    box_h = 280
    box_y = 36
    boxes = []
    for i in range(4):
        x = margin + i * (box_w + gap)
        boxes.append((x, box_y, x + box_w, box_y + box_h))
    for i, box in enumerate(boxes):
        x0, y0, x1, y1 = box
        fill = warm if i == 3 else wash
        outline = amber if i == 3 else navy
        stroke = 8 if i == 3 else 5
        pen.rectangle([x0, y0, x1, y1], fill=fill, outline=outline, width=stroke)
        title_font = _fit_font(serif, titles[i], box_w - 48, 64, 36)
        sub_font = _fit_font(sans, subtitles[i], box_w - 48, 36, 24)
        block = [(titles[i], title_font, navy), (subtitles[i], sub_font, slate)]
        heights = []
        for text, font, _color in block:
            b = font.getbbox(text)
            heights.append(b[3] - b[1])
        gap_px = 22
        total = sum(heights) + gap_px
        y = (y0 + y1) / 2 - total / 2
        for (text, font, color), hgt in zip(block, heights):
            b = font.getbbox(text)
            tw = b[2] - b[0]
            pen.text(((x0 + x1 - tw) / 2 - b[0], y - b[1]), text, font=font, fill=color)
            y += hgt + gap_px
    label_font = _font(sans_b, 32)
    for i, label in enumerate(arrows):
        x1 = boxes[i][2]
        x2 = boxes[i + 1][0]
        y = box_y + box_h / 2
        pen.line((x1 + 16, y, x2 - 28, y), fill=navy, width=6)
        pen.polygon(
            [(x2 - 10, y), (x2 - 32, y - 14), (x2 - 32, y + 14)],
            fill=navy,
        )
        b = label_font.getbbox(label)
        tw = b[2] - b[0]
        mid = (x1 + x2) / 2
        pen.text((mid - tw / 2 - b[0], box_y + box_h + 22 - b[1]), label, font=label_font, fill=slate)
    used = box_y + box_h + 78
    fig = fig.crop((0, 0, width, used))
    pen = ImageDraw.Draw(fig)
    pen.rectangle([8, 8, width - 9, used - 9], outline=(197, 208, 216), width=3)
    fig.save(ASSETS / "signal-path.png", "PNG")


def escape(text: str) -> str:
    return (
        text.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    )


def inline(text: str, mono_size: float = 9.5, body_size: float = 11) -> str:
    pattern = re.compile(r"`([^`]+)`|\*\*(.+?)\*\*|\*(.+?)\*")
    out = []
    pos = 0
    for match in pattern.finditer(text):
        out.append(escape(text[pos : match.start()]))
        if match.group(1) is not None:
            code = escape(match.group(1))
            out.append(f'<font name="{F["mono"]}" size="{mono_size}">{code}</font>')
        elif match.group(2) is not None:
            out.append("<b>" + inline(match.group(2), mono_size, body_size) + "</b>")
        else:
            out.append("<i>" + escape(match.group(3)) + "</i>")
        pos = match.end()
    out.append(escape(text[pos:]))
    result = "".join(out)
    # Georgia has no arrow or ellipsis. Segoe does.
    arrow = f'<font name="{F["sans"]}" size="{body_size}">\u2192</font>'
    ellipsis = f'<font name="{F["sans"]}" size="{body_size}">\u2026</font>'
    return result.replace("\u2192", arrow).replace("\u2026", ellipsis)


def make_styles() -> dict:
    body = ParagraphStyle(
        "Body",
        fontName=F["body"],
        fontSize=11,
        leading=14.5,
        textColor=INK,
        alignment=TA_LEFT,
        spaceBefore=0,
        spaceAfter=8,
        allowWidows=0,
    )
    return {
        "body": body,
        "h1": ParagraphStyle(
            "H1",
            fontName=F["sans_b"],
            fontSize=18,
            leading=22,
            textColor=NAVY,
            spaceBefore=0,
            spaceAfter=2,
        ),
        "h2": ParagraphStyle(
            "H2",
            fontName=F["sans_b"],
            fontSize=13.5,
            leading=17,
            textColor=NAVY,
            spaceBefore=12,
            spaceAfter=4,
        ),
        "h3": ParagraphStyle(
            "H3",
            fontName=F["sans_b"],
            fontSize=11.5,
            leading=14,
            textColor=HexColor("#243F50"),
            spaceBefore=9,
            spaceAfter=3,
        ),
        "bullet": ParagraphStyle(
            "Bullet",
            fontName=F["sans_b"],
            fontSize=11,
            leading=14.5,
            textColor=NAVY,
            alignment=TA_RIGHT,
        ),
        "cell": ParagraphStyle(
            "Cell",
            fontName=F["sans"],
            fontSize=9,
            leading=11.6,
            textColor=INK,
        ),
        "cell_h": ParagraphStyle(
            "CellHead",
            fontName=F["sans_b"],
            fontSize=8.5,
            leading=11,
            textColor=white,
        ),
        "caption": ParagraphStyle(
            "Caption",
            fontName=F["sans_i"],
            fontSize=9,
            leading=12,
            textColor=SLATE,
            spaceBefore=3,
            spaceAfter=8,
        ),
        "code": ParagraphStyle(
            "Code",
            fontName=F["mono"],
            fontSize=8.5,
            leading=11.5,
            textColor=INK,
        ),
        "mono_line": ParagraphStyle(
            "MonoLine",
            fontName=F["mono"],
            fontSize=8.5,
            leading=11.2,
            textColor=INK,
            spaceBefore=0,
            spaceAfter=1,
        ),
        "call_label": ParagraphStyle(
            "CallLabel",
            fontName=F["sans_b"],
            fontSize=9,
            leading=12,
            textColor=AMBER_DEEP,
            spaceAfter=4,
        ),
        "note_label": ParagraphStyle(
            "NoteLabel",
            fontName=F["sans_b"],
            fontSize=9,
            leading=12,
            textColor=NAVY,
            spaceAfter=4,
        ),
        "dialog_label": ParagraphStyle(
            "DialogLabel",
            fontName=F["sans_b"],
            fontSize=9,
            leading=12,
            textColor=SLATE,
            spaceAfter=4,
        ),
        "toc1": ParagraphStyle(
            "TOC1",
            fontName=F["sans_b"],
            fontSize=11,
            leading=14,
            textColor=NAVY,
            leftIndent=0,
            firstLineIndent=0,
            rightIndent=28,
            spaceBefore=7,
            spaceAfter=0,
        ),
        "toc2": ParagraphStyle(
            "TOC2",
            fontName=F["sans"],
            fontSize=10,
            leading=13,
            textColor=SLATE,
            leftIndent=14,
            firstLineIndent=0,
            rightIndent=28,
            spaceBefore=1,
            spaceAfter=0,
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
            fontSize=9,
            leading=12,
            textColor=NAVY,
        ),
        "cover_key": ParagraphStyle(
            "CoverKey",
            fontName=F["sans_b"],
            fontSize=9,
            leading=12,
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
        "contents": ParagraphStyle(
            "ContentsTitle",
            fontName=F["sans_b"],
            fontSize=18,
            leading=22,
            textColor=NAVY,
            spaceAfter=2,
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
        # Keep a chapter title with its rule. Section titles must not
        # drag a whole table onto the next page.
        self.keepWithNext = level == 0


class AccentRule(Flowable):
    def __init__(self):
        super().__init__()
        self.keepWithNext = False

    def wrap(self, aw, ah):
        self.width = aw
        return aw, 12

    def draw(self):
        self.canv.setStrokeColor(AMBER)
        self.canv.setLineWidth(2.4)
        self.canv.line(0, 5, 48, 5)


class Figure(Flowable):
    def __init__(self, path: Path, caption: str, max_width: float, styles):
        super().__init__()
        self.path = str(path)
        self.caption = caption
        self.max_width = max_width
        self.styles = styles

    def wrap(self, aw, ah):
        with PILImage.open(self.path) as im:
            iw, ih = im.size
        w = min(self.max_width, aw)
        h = w * ih / float(iw)
        cap = Paragraph(inline(self.caption, 9), self.styles["caption"])
        cw, ch = cap.wrap(w, 400)
        self._w = w
        self._h = h
        self._cap = cap
        self._ch = ch
        self.width = w
        self.height = h + 4 + ch
        return self.width, self.height

    def draw(self):
        self.canv.drawImage(
            self.path, 0, self._ch + 4, width=self._w, height=self._h, mask="auto"
        )
        self._cap.drawOn(self.canv, 0, 0)

    def split(self, aw, ah):
        return []


class ManualTOC(TableOfContents):
    """TOC with navy links and no underline."""

    def wrap(self, availWidth, availHeight):
        from ast import literal_eval
        from reportlab.platypus.paragraph import Paragraph as RLParagraph

        if len(self._lastEntries) == 0:
            entries = [(0, "Contents", 0, None)]
        else:
            entries = self._lastEntries

        def draw_end(canvas, kind, label):
            label = label.split(",")
            page, level, key = int(label[0]), int(label[1]), literal_eval(label[2])
            style = self.getLevelStyle(level)
            dot = " . " if self.dotsMinLevel >= 0 and level >= self.dotsMinLevel else ""
            from reportlab.platypus.tableofcontents import drawPageNumbers

            drawPageNumbers(canvas, style, [(page, key)], availWidth, availHeight, dot)

        self.canv.setNamedCB("drawTOCEntryEnd", draw_end)
        table_data = []
        for level, text, page_num, key in entries:
            style = self.getLevelStyle(level)
            if key:
                text = (
                    f'<a href="#{key}" color="#1B3A4B" underline="no">{text}</a>'
                )
                key_val = repr(key).replace(",", "\\x2c")
            else:
                key_val = None
            para = RLParagraph(
                f'{text}<onDraw name="drawTOCEntryEnd" label="{page_num},{level},{key_val}"/>',
                style,
            )
            if style.spaceBefore:
                table_data.append([Spacer(1, style.spaceBefore)])
            table_data.append([para])
        self._table = Table(table_data, colWidths=(availWidth,))
        self._table.setStyle(self.tableStyle)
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


class ManualDoc(BaseDocTemplate):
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
        if flowable.level <= 1:
            self.notify(
                "TOCEntry",
                (flowable.level, flowable.toc_text, int(self.page), flowable.key),
            )


def set_meta(c):
    c.setTitle("PactorRATT Operator Manual")
    c.setAuthor("PactorRATT")
    c.setSubject("Operator manual for PactorRATT_Alpha")
    c.setCreator("PactorRATT operator manual")
    c.setKeywords("PactorRATT, Pactor, PK-232, PK-900, SCS PTC, P4dragon, DXP38, Host Mode")
    try:
        c.setViewerPreference("DisplayDocTitle", "true")
    except Exception:
        pass


def draw_cover(c, doc, meta):
    set_meta(c)
    c.saveState()
    c.setFillColor(NAVY)
    c.rect(0, 552, PAGE_W, PAGE_H - 552, fill=1, stroke=0)
    c.setFillColor(AMBER)
    c.rect(0, 546, PAGE_W, 6, fill=1, stroke=0)

    mark = str(ASSETS / "cover-mark.png")
    c.drawImage(mark, 56, 590, width=142, height=142, mask="auto")

    c.setFillColor(HexColor("#D5DEE6"))
    c.setFont(F["sans"], 9)
    c.drawString(220, 708, meta.get("product", "PactorRATT_Alpha"))
    c.setFillColor(white)
    c.setFont(F["sans_b"], 28)
    c.drawString(220, 672, "Operator Manual")
    c.setFillColor(HexColor("#E4EBF0"))
    c.setFont(F["sans"], 11.5)
    c.drawString(220, 648, "Pactor chat with AEA, SCS and HAL modems")
    c.setFillColor(HexColor("#E7B56A"))
    c.setFont(F["sans_b"], 12)
    c.drawString(220, 616, "Version  " + meta.get("version", ""))
    c.setFillColor(white)
    c.setFont(F["sans"], 11)
    c.drawString(220, 598, meta.get("date", "December 2026"))

    styles = doc.cover_styles
    intro = Paragraph(
        "For the licensed amateur who installs PactorRATT, connects a modem, "
        "and uses it for Pactor chat. This manual covers setup, the screens, "
        "and the limits. It is not a programmer's guide, and it does not replace the modem's own manual.",
        styles["cover_intro"],
    )
    iw, ih = intro.wrap(FRAME_W, 140)
    intro_y = 524 - ih
    intro.drawOn(c, LEFT, intro_y)

    label = Paragraph("DOCUMENT CONTROL", styles["cover_label"])
    lw, lh = label.wrap(FRAME_W, 40)
    label_y = intro_y - 22 - lh
    label.drawOn(c, LEFT, label_y)

    rows_src = [
        ("Document", "Operator Manual"),
        ("Software version", meta.get("version_note", "")),
        ("Date", meta.get("date", "December 2026")),
        ("Audience", meta.get("audience", "Licensed amateur operator")),
        ("License", meta.get("license", "AGPL-3.0")),
    ]
    data = []
    for key, val in rows_src:
        data.append(
            [
                Paragraph(escape(key), styles["cover_key"]),
                Paragraph(escape(val), styles["cover_val"]),
            ]
        )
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
                ("TOPPADDING", (0, 0), (-1, -1), 5),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
                ("LINEBELOW", (0, 0), (-1, -2), 0.3, HAIR),
                ("LINEABOVE", (0, 0), (-1, 0), 1.25, NAVY),
                ("LINEBELOW", (0, -1), (-1, -1), 1.25, NAVY),
                ("BACKGROUND", (0, 0), (0, -1), ROW),
            ]
        )
    )
    tw, th = table.wrap(FRAME_W, 400)
    table_y = label_y - 8 - th
    table.drawOn(c, LEFT, table_y)

    warn = Paragraph(
        "<b>Read “Before you start” before you connect a radio.</b> "
        "The program can leave the transmitter keyed. Do not leave it unattended.",
        styles["cover_warn"],
    )
    ww, wh = warn.wrap(FRAME_W - 22, 120)
    warn_h = wh + 16
    warn_y = table_y - 18 - warn_h
    c.setFillColor(WARN_BG)
    c.roundRect(LEFT, warn_y, FRAME_W, warn_h, 2, fill=1, stroke=0)
    c.setFillColor(AMBER)
    c.rect(LEFT, warn_y, 5, warn_h, fill=1, stroke=0)
    warn.drawOn(c, LEFT + 14, warn_y + 8)

    chapters = [
        "1  Before you start",
        "2  What PactorRATT is",
        "3  How the pieces fit",
        "4  Install",
        "5  First start",
        "6  Connecting the modem",
        "7  Daily operation",
        "8  Settings",
        "9  Screens and controls",
        "10  Files next to the program",
        "11  When something goes wrong",
        "12  Safety and limits",
    ]
    chap_style = ParagraphStyle(
        "CoverChap",
        fontName=F["sans"],
        fontSize=9.5,
        leading=13,
        textColor=INK,
    )
    left_items = "<br/>".join(escape(item) for item in chapters[:6])
    right_items = "<br/>".join(escape(item) for item in chapters[6:])
    chap_head = Paragraph("CHAPTERS", styles["cover_label"])
    hw, hh = chap_head.wrap(FRAME_W, 30)
    head_y = warn_y - 20 - hh
    chap_head.drawOn(c, LEFT, head_y)
    left_p = Paragraph(left_items, chap_style)
    right_p = Paragraph(right_items, chap_style)
    col_w = (FRAME_W - 16) / 2
    lw, lh = left_p.wrap(col_w, 200)
    rw, rh = right_p.wrap(col_w, 200)
    list_y = head_y - 6 - max(lh, rh)
    if list_y > 48:
        left_p.drawOn(c, LEFT, list_y)
        right_p.drawOn(c, LEFT + col_w + 16, list_y)

    c.setFillColor(SLATE)
    c.setFont(F["sans"], 8.5)
    c.drawString(LEFT, 32, "PactorRATT Operator Manual")
    c.setFillColor(NAVY)
    c.setFont(F["sans_b"], 9)
    c.drawRightString(PAGE_W - RIGHT, 32, "1")
    c.restoreState()


def draw_body(c, doc):
    set_meta(c)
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
    c.drawString(LEFT, 28, "Operator Manual  |  December 2026")
    c.setFillColor(NAVY)
    c.setFont(F["sans_b"], 9)
    c.drawRightString(PAGE_W - RIGHT, 28, str(doc.page))
    c.restoreState()


def split_row(line: str) -> list[str]:
    text = line.strip()
    if text.startswith("|"):
        text = text[1:]
    if text.endswith("|"):
        text = text[:-1]
    cells = []
    buf = []
    i = 0
    while i < len(text):
        if text[i] == "\\" and i + 1 < len(text) and text[i + 1] == "|":
            buf.append("|")
            i += 2
            continue
        if text[i] == "|":
            cells.append("".join(buf).strip())
            buf = []
            i += 1
            continue
        buf.append(text[i])
        i += 1
    cells.append("".join(buf).strip())
    return cells


def is_separator(cells: list[str]) -> bool:
    if not cells:
        return False
    return all(re.fullmatch(r":?-{3,}:?", cell.replace(" ", "")) for cell in cells)


def least_width(cell) -> float:
    """All of a short text on one line, and no word of a longer one cut in two."""
    whole = sum(pdfmetrics.stringWidth(part.text, part.fontName, part.fontSize) for part in cell.frags)
    return whole if whole <= 84 else cell.minWidth()


def fit_words(col_w: list[float], data: list) -> list[float]:
    """A column that is too narrow for what is in it gets room from the others."""
    padding = 9
    need = [max(least_width(row[i]) for row in data) + padding for i in range(len(col_w))]
    missing = sum(max(0, n - w) for n, w in zip(need, col_w))
    spare = sum(max(0, w - n) for n, w in zip(need, col_w))
    if missing == 0 or missing > spare:
        return col_w
    return [n if w < n else w - (w - n) * missing / spare for n, w in zip(need, col_w)]


def make_table(rows: list[list[str]], widths, styles, total_width: float):
    mono = F["mono"]
    header = []
    body_rows = []
    for col in rows[0]:
        # All of it is bold already.
        header.append(Paragraph(escape(col.replace("**", "")), styles["cell_h"]))
    for row in rows[1:]:
        body_rows.append(
            [Paragraph(inline(cell, 8, 9), styles["cell"]) for cell in row]
        )
    # Pad short rows.
    ncol = len(rows[0])
    for row in body_rows:
        while len(row) < ncol:
            row.append(Paragraph("", styles["cell"]))
    data = [header] + body_rows
    if widths and abs(sum(widths) - 100) < 1.5:
        col_w = [total_width * w / 100.0 for w in widths]
    else:
        scores = []
        for i in range(ncol):
            score = 8
            for row in rows:
                if i < len(row):
                    score = max(score, min(len(row[i]), 90))
            scores.append(score)
        scale = sum(scores) or 1
        col_w = [total_width * s / scale for s in scores]
    col_w = fit_words(col_w, data)
    # Keep the sum exact.
    col_w[-1] = total_width - sum(col_w[:-1])
    table = Table(data, colWidths=col_w, repeatRows=1)
    table.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (-1, 0), NAVY),
                ("TEXTCOLOR", (0, 0), (-1, 0), white),
                ("FONTNAME", (0, 0), (-1, 0), F["sans_b"]),
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("LEFTPADDING", (0, 0), (-1, -1), 4),
                ("RIGHTPADDING", (0, 0), (-1, -1), 4),
                ("TOPPADDING", (0, 0), (-1, 0), 5),
                ("BOTTOMPADDING", (0, 0), (-1, 0), 5),
                ("TOPPADDING", (0, 1), (-1, -1), 3.5),
                ("BOTTOMPADDING", (0, 1), (-1, -1), 3.5),
                ("ROWBACKGROUNDS", (0, 1), (-1, -1), [white, ROW]),
                ("LINEBELOW", (0, 0), (-1, 0), 0, NAVY),
                ("LINEBELOW", (0, 1), (-1, -2), 0.25, HAIR),
                ("BOX", (0, 0), (-1, -1), 0.6, NAVY),
            ]
        )
    )
    table.spaceBefore = 4
    table.spaceAfter = 10
    table.hAlign = "LEFT"
    return table


def make_list(items: list[str], ordered: bool, styles, width: float, mono_size: float):
    rows = []
    gutter = 28 if ordered else 16
    for index, item in enumerate(items, 1):
        mark = f"{index}." if ordered else "•"
        rows.append(
            [
                Paragraph(mark, styles["bullet"]),
                Paragraph(inline(item, mono_size), styles["body"]),
            ]
        )
    table = Table(rows, colWidths=[gutter, width - gutter])
    table.setStyle(
        TableStyle(
            [
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("LEFTPADDING", (0, 0), (-1, -1), 0),
                ("RIGHTPADDING", (0, 0), (0, -1), 6),
                ("RIGHTPADDING", (1, 0), (1, -1), 0),
                ("TOPPADDING", (0, 0), (-1, -1), 1),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 2),
            ]
        )
    )
    table.spaceBefore = 1
    table.spaceAfter = 8
    return table


def make_callout(kind: str, title: str, inner: list, width: float, styles):
    if kind == "warning":
        bar, bg, label_style, label = AMBER, WARN_BG, styles["call_label"], "WARNING"
    elif kind == "note":
        bar, bg, label_style, label = NAVY, NOTE_BG, styles["note_label"], "NOTE"
    else:
        bar, bg, label_style, label = SLATE, DIALOG_BG, styles["dialog_label"], "ON THE SCREEN"
    head = label if not title else f"{label}  —  {title}"
    blocks = [Paragraph(escape(head), label_style)]
    blocks.extend(inner)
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
    table.spaceBefore = 6
    table.spaceAfter = 8
    return KeepTogether([table])


def make_code_block(lines: list[str], width: float, styles):
    blocks = []
    for line in lines:
        if line.strip() == "":
            blocks.append(Spacer(1, 6))
        else:
            lead = len(line) - len(line.lstrip(" "))
            text = ("&nbsp;" * lead) + escape(line.lstrip(" "))
            blocks.append(Paragraph(text, styles["code"]))
    if not blocks:
        blocks.append(Paragraph(" ", styles["code"]))
    table = Table([["", blocks]], colWidths=[5, width - 5])
    table.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (0, 0), NAVY),
                ("BACKGROUND", (1, 0), (1, 0), CODE_BG),
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("LEFTPADDING", (0, 0), (0, 0), 0),
                ("RIGHTPADDING", (0, 0), (0, 0), 0),
                ("TOPPADDING", (0, 0), (0, 0), 0),
                ("BOTTOMPADDING", (0, 0), (0, 0), 0),
                ("LEFTPADDING", (1, 0), (1, 0), 8),
                ("RIGHTPADDING", (1, 0), (1, 0), 8),
                ("TOPPADDING", (1, 0), (1, 0), 6),
                ("BOTTOMPADDING", (1, 0), (1, 0), 6),
            ]
        )
    )
    table.spaceBefore = 4
    table.spaceAfter = 8
    return KeepTogether([table])


def dialog_blocks(raw_lines: list[str], styles) -> list:
    blocks = []
    for line in raw_lines:
        if line.strip() == "":
            blocks.append(Spacer(1, 7))
        else:
            text = escape(line).replace("  ", "&nbsp;&nbsp;")
            blocks.append(Paragraph(text, styles["mono_line"]))
    return blocks


def parse_front_matter(text: str):
    if not text.startswith("---"):
        return {}, text
    end = text.find("\n---", 3)
    if end < 0:
        return {}, text
    meta = {}
    for line in text[3:end].splitlines():
        if ":" in line:
            key, val = line.split(":", 1)
            meta[key.strip()] = val.strip()
    return meta, text[end + 4 :].lstrip("\n")


def parse_markdown(text: str, styles) -> list:
    _meta, body = parse_front_matter(text)
    lines = body.splitlines()
    keys = {"n": 0}
    pending = {"cols": None}
    state = {"seen_h1": False}

    def next_key():
        keys["n"] += 1
        return f"sec{keys['n']}"

    def parse_range(start: int, stop: int, width: float, mono_size: float):
        flow = []
        i = start
        while i < stop:
            line = lines[i]
            stripped = line.strip()
            if stripped == "":
                i += 1
                continue
            if stripped == ":::":
                return flow, i
            if stripped.startswith(":::"):
                head = stripped[3:].strip()
                parts = head.split(None, 1)
                kind = parts[0].lower() if parts else "note"
                title = parts[1] if len(parts) > 1 else ""
                i += 1
                if kind == "dialog":
                    raw = []
                    while i < stop and lines[i].strip() != ":::":
                        raw.append(lines[i])
                        i += 1
                    inner = dialog_blocks(raw, styles)
                else:
                    inner, i = parse_range(i, stop, width - 22, mono_size)
                if i < stop and lines[i].strip() == ":::":
                    i += 1
                flow.append(make_callout(kind, title, inner, width, styles))
                continue
            if stripped.startswith("```"):
                i += 1
                raw = []
                while i < stop and not lines[i].strip().startswith("```"):
                    raw.append(lines[i])
                    i += 1
                if i < stop:
                    i += 1
                flow.append(make_code_block(raw, width, styles))
                continue
            if stripped.startswith("{cols:"):
                nums = re.findall(r"[\d.]+", stripped)
                pending["cols"] = [float(n) for n in nums]
                i += 1
                continue
            if stripped.startswith("!["):
                match = re.match(r"!\[([^\]]*)\]\(([^)]+)\)", stripped)
                if match:
                    caption, rel = match.group(1), match.group(2)
                    flow.append(Figure(HERE / rel, caption, width, styles))
                i += 1
                continue
            if stripped.startswith("# "):
                if not state["seen_h1"]:
                    flow.append(PageBreak())
                    state["seen_h1"] = True
                else:
                    # Start a chapter on this page when a useful block of space remains.
                    flow.append(CondPageBreak(188))
                flow.append(Heading(stripped[2:].strip(), styles["h1"], 0, next_key()))
                flow.append(AccentRule())
                i += 1
                continue
            if stripped.startswith("## "):
                flow.append(CondPageBreak(96))
                flow.append(Heading(stripped[3:].strip(), styles["h2"], 1, next_key()))
                i += 1
                continue
            if stripped.startswith("### "):
                flow.append(CondPageBreak(72))
                flow.append(Heading(stripped[4:].strip(), styles["h3"], 2, next_key()))
                i += 1
                continue
            if stripped.startswith("|"):
                raw_rows = []
                while i < stop and lines[i].strip().startswith("|"):
                    raw_rows.append(split_row(lines[i]))
                    i += 1
                parsed = []
                for row in raw_rows:
                    if is_separator(row):
                        continue
                    parsed.append(row)
                if parsed:
                    cols = pending["cols"]
                    pending["cols"] = None
                    flow.append(make_table(parsed, cols, styles, width))
                continue
            if stripped.startswith("- "):
                items = []
                while i < stop and lines[i].strip().startswith("- "):
                    items.append(lines[i].strip()[2:].strip())
                    i += 1
                flow.append(make_list(items, False, styles, width, mono_size))
                continue
            if re.match(r"\d+\.\s", stripped):
                items = []
                while i < stop and re.match(r"\d+\.\s", lines[i].strip()):
                    items.append(re.sub(r"^\d+\.\s+", "", lines[i].strip()))
                    i += 1
                flow.append(make_list(items, True, styles, width, mono_size))
                continue
            para = [stripped]
            i += 1
            while i < stop:
                nxt = lines[i].strip()
                if nxt == "" or nxt.startswith(
                    ("#", "|", "- ", ":::", "```", "![", "{cols:")
                ) or re.match(r"\d+\.\s", nxt):
                    break
                para.append(nxt)
                i += 1
            if para[-1].endswith(":") and not (flow and isinstance(flow[-1], Heading)):
                # What it announces starts on the same page. A heading above has seen to that already.
                flow.append(CondPageBreak(84))
            flow.append(Paragraph(inline(" ".join(para), mono_size), styles["body"]))
        return flow, i

    flow, _end = parse_range(0, len(lines), FRAME_W, 9.5)
    return flow


def build(qa: bool = False) -> None:
    register_fonts()
    generate_assets()
    styles = make_styles()
    meta, _rest = parse_front_matter(SOURCE.read_text(encoding="utf-8"))
    body = parse_markdown(SOURCE.read_text(encoding="utf-8"), styles)

    doc_holder = {}
    toc = ManualTOC()
    toc.levelStyles = [styles["toc1"], styles["toc2"]]
    toc.dotsMinLevel = 0
    sync = SectionSync(doc_holder)

    story = [
        NextPageTemplate("body"),
        PageBreak(),
        # Shows nothing. At the end it would get an empty page when the last one is full.
        sync,
        Paragraph("Contents", styles["contents"]),
        AccentRule(),
        Spacer(1, 4),
        toc,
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
    cover_frame = Frame(
        LEFT,
        FRAME_BOTTOM,
        FRAME_W,
        FRAME_H,
        id="cover",
        showBoundary=0,
    )
    doc = ManualDoc(
        str(PDF_PATH),
        pagesize=letter,
        title="PactorRATT Operator Manual",
        author="PactorRATT",
    )
    doc.cover_styles = styles
    doc_holder["doc"] = doc
    doc.addPageTemplates(
        [
            PageTemplate(
                id="cover",
                frames=[cover_frame],
                onPage=lambda c, d: draw_cover(c, d, meta),
            ),
            PageTemplate(id="body", frames=[frame], onPage=draw_body),
        ]
    )
    doc.multiBuild(story)
    check_text(PDF_PATH)
    if qa:
        render_qa(PDF_PATH)


def check_text(path: Path) -> None:
    from pypdf import PdfReader

    reader = PdfReader(str(path))
    pages = len(reader.pages)
    text = []
    for page in reader.pages:
        text.append(page.extract_text() or "")
    blob = "\n".join(text)
    required = [
        "Call (ARQ)",
        "Monitor (FEC)",
        "settings.json",
        "9600",
        "File",
        "Exit",
        "Save transcript",
        "break my stuff",
        "Risk it for the Biscuit",
        "Disconnect when sent",
        "Version",
        "Long path",
        "Being called",
        "Contents",
        "Operator Manual",
    ]
    missing = [item for item in required if item not in blob]
    print(f"Pages: {pages}")
    print(f"Characters extracted: {len(blob)}")
    if "Placeholder for table of contents" in blob or blob.count("Contents") and "Before you start" not in blob:
        print("WARNING: TOC may be unresolved")
    if missing:
        print("MISSING: " + ", ".join(missing))
        raise SystemExit(1)
    if pages < 20 or pages > 48:
        print(f"WARNING: page count {pages} is outside the expected 20-40 range")
    else:
        print("Key strings present.")


def render_qa(path: Path) -> None:
    import pypdfium2 as pdfium

    out = HERE / "_qa"
    out.mkdir(parents=True, exist_ok=True)
    pdf = pdfium.PdfDocument(str(path))
    scale = 140 / 72
    print(f"Rendering {len(pdf)} pages to {out}")
    for index in range(len(pdf)):
        page = pdf[index]
        bitmap = page.render(scale=scale)
        image = bitmap.to_pil()
        image.save(out / f"page_{index + 1:02d}.png")
        page.close()
    pdf.close()
    print(f"Rendered {len(list(out.glob('page_*.png')))} pages")


if __name__ == "__main__":
    build(qa="--qa" in sys.argv)
