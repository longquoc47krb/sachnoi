"""Generate synthetic test books from public-domain Wikisource EPUBs.

Usage: python -I gen_testdata.py <download_dir> <books_dir> <html_out_dir>
"""
import html
import html.parser
import posixpath
import re
import sys
import unicodedata
import zipfile
from pathlib import Path

import docx

sys.stdout.reconfigure(encoding="utf-8")
DL, BOOKS, HTML_OUT =(Path(p) for p in sys.argv[1:4])
BLOCK = {"p", "div", "br", "h1", "h2", "h3", "h4", "li", "tr", "blockquote", "section"}
SKIP = {"script", "style", "head"}


class TextExtractor(html.parser.HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts, self.skip = [], 0

    def handle_starttag(self, tag, attrs):
        if tag in SKIP:
            self.skip += 1
        elif tag in BLOCK:
            self.parts.append("\n")

    def handle_endtag(self, tag):
        if tag in SKIP:
            self.skip -= 1
        elif tag in BLOCK:
            self.parts.append("\n")

    def handle_data(self, data):
        if not self.skip:
            self.parts.append(data)

    def text(self):
        t = "".join(self.parts)
        lines = [re.sub(r"[ \t ]+", " ", ln).strip() for ln in t.split("\n")]
        return "\n".join(ln for ln in lines if ln)


def epub_chapters(path):
    """Return [(title, text)] in spine order, skipping Wikisource front/back matter."""
    z = zipfile.ZipFile(path)
    container = z.read("META-INF/container.xml").decode()
    opf_path = re.search(r'full-path="([^"]+)"', container).group(1)
    opf = z.read(opf_path).decode()
    base = posixpath.dirname(opf_path)
    items = dict(re.findall(r'<item\b[^>]*?id="([^"]+)"[^>]*?href="([^"]+)"', opf))
    items.update({i: h for h, i in re.findall(r'<item\b[^>]*?href="([^"]+)"[^>]*?id="([^"]+)"', opf)})
    spine = re.findall(r'<itemref\b[^>]*idref="([^"]+)"', opf)
    out = []
    for idref in spine:
        href = items[idref]
        if not re.match(r"c\d+_", posixpath.basename(href)):
            continue  # title page, about, credits
        raw = z.read(posixpath.join(base, href)).decode("utf-8")
        title_m = re.search(r"<title>(.*?)</title>", raw, re.S)
        p = TextExtractor()
        p.feed(raw)
        body = p.text()
        title = html.unescape(title_m.group(1)).strip() if title_m else ""
        # Drop Wikisource navigation header lines (title repeated, "← … →").
        lines = [ln for ln in body.split("\n") if not re.search(r"[←→]", ln)]
        out.append((title, "\n".join(lines)))
    return out


def roman_part(title):
    m = re.search(r"\b([IVXLC]+)$", title)
    return m.group(1) if m else title


TONES = {"̀", "́", "̃", "̉", "̣"}


def to_cp1258(text):
    """Windows-1258 keeps base vowels precomposed (â ê ô ă ơ ư đ) and tone marks as combining chars."""
    out = []
    for ch in unicodedata.normalize("NFC", text):
        d = unicodedata.normalize("NFD", ch)
        tones = "".join(c for c in d if c in TONES)
        base = unicodedata.normalize("NFC", "".join(c for c in d if c not in TONES))
        out.append(base + tones)
    return "".join(out).replace("…", "...").encode("cp1258", errors="replace")


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    (path.write_bytes if isinstance(data, bytes) else lambda d: path.write_text(d, encoding="utf-8", newline="\n"))(data)
    print(f"{path.relative_to(BOOKS)}  {path.stat().st_size:,} B")


tatden = [c for c in epub_chapters(DL / "tatden.epub") if re.fullmatch(r"[IVXLC]+", c[0])]
totam = [c for c in epub_chapters(DL / "totam.epub") if c[0].startswith("Chương")]
print("Tắt đèn chapters:", len(tatden), "| Tố Tâm chapters:", len(totam))

# TXT UTF-8 with "Chương …" headings (tests auto chapter split).
txt = "TẮT ĐÈN\nNgô Tất Tố\n\n" + "\n\n".join(f"Chương {roman_part(t)}\n\n{b}" for t, b in tatden) + "\n"
write(BOOKS / "txt/01-tatden-utf8.txt", txt)

# TXT Windows-1258 (decomposed tones), CRLF like old Windows files.
txt2 = "TẮT ĐÈN (chương I–VIII)\r\nNgô Tất Tố\r\n\r\n" + "\r\n\r\n".join(
    f"Chương {roman_part(t)}\r\n\r\n" + b.replace("\n", "\r\n") for t, b in tatden[:8]
)
write(BOOKS / "txt/02-tatden-cp1258.txt", to_cp1258(txt2))

# DOCX with real heading styles.
d = docx.Document()
d.core_properties.title, d.core_properties.author = "Tắt đèn (chương IX–XV)", "Ngô Tất Tố"
d.add_heading("Tắt đèn", 0)
for t, b in tatden[8:15]:
    d.add_heading(f"Chương {roman_part(t)}", 1)
    for para in b.split("\n"):
        d.add_paragraph(para)
p = BOOKS / "docx/01-tatden.docx"
p.parent.mkdir(parents=True, exist_ok=True)
d.save(p)
print(f"{p.relative_to(BOOKS)}  {p.stat().st_size:,} B")

# HTML sources for Chrome-printed PDFs.
CSS = """
@page { size: A5; margin: 18mm 14mm; }
body { font-family: 'Times New Roman', serif; font-size: 11pt; text-align: justify; line-height: 1.35; }
.hdr, .ftr { position: fixed; left: 0; right: 0; font-size: 8pt; color: #555; text-align: center; }
.hdr { top: -12mm; } .ftr { bottom: -12mm; }
h2 { break-before: page; text-align: center; }
"""


def page(title, chapters, extra_css="", nfd=False, header=True):
    body = "".join(
        f"<h2>Chương {html.escape(roman_part(t))}</h2>" + "".join(f"<p>{html.escape(x)}</p>" for x in b.split("\n"))
        for t, b in chapters
    )
    hf = f'<div class="hdr">{title.upper()}</div><div class="ftr">{title} — bản thử nghiệm</div>' if header else ""
    doc = f"<!doctype html><html lang=vi><meta charset=utf-8><title>{title}</title><style>{CSS}{extra_css}</style><body>{hf}{body}</body></html>"
    return unicodedata.normalize("NFD", doc) if nfd else doc


HTML_OUT.mkdir(parents=True, exist_ok=True)
(HTML_OUT / "04-tatden-nfd.html").write_text(page("Tắt đèn", tatden[:4], nfd=True), encoding="utf-8")
(HTML_OUT / "05-totam-2col.html").write_text(
    page("Tố Tâm", totam, extra_css="body{column-count:2;column-gap:7mm;font-size:9.5pt} h2{column-span:all}"),
    encoding="utf-8",
)
(HTML_OUT / "01-tatden-nfc.html").write_text(page("Tắt đèn", tatden), encoding="utf-8")
print("html written")
