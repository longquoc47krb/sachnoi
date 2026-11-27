#!/usr/bin/env bash
# Re-creates testdata/books/ from public sources. Run from the repo root:
#   bash testdata/tools/fetch_testdata.sh
# Needs: curl, python 3 with python-docx, Google Chrome (for HTML -> PDF).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
CACHE="$ROOT/testdata/.cache"
BOOKS="$ROOT/testdata/books"
mkdir -p "$CACHE/dl" "$CACHE/html" "$BOOKS"/{epub,mobi,pdf,txt,docx,reference}

get() { # url dest
  [ -s "$2" ] && return 0
  echo "GET $1"
  curl -fsSL --retry 3 --max-time 900 -o "$2" "$1"
}

WS="https://ws-export.wmcloud.org/?lang=vi&format=epub-3&page="
PG="https://gutenberg.pglaf.org/cache/epub"
SE="https://standardebooks.org/ebooks"
IA="https://archive.org/download"

get "${WS}Truy%E1%BB%87n_Ki%E1%BB%81u" "$CACHE/dl/kieu.epub"
get "${WS}T%E1%BA%AFt_%C4%91%C3%A8n" "$CACHE/dl/tatden.epub"
get "${WS}T%E1%BB%91_T%C3%A2m" "$CACHE/dl/totam.epub"
get "${WS}L%E1%BB%A5c_V%C3%A2n_Ti%C3%AAn" "$CACHE/dl/lucvantien.epub"
get "$PG/11/pg11-images-3.epub" "$CACHE/dl/g11-images-3.epub"
get "$PG/1342/pg1342.epub" "$CACHE/dl/g1342.epub"
get "$PG/11/pg11.mobi" "$CACHE/dl/g11.mobi"
get "$SE/sun-tzu/the-art-of-war/lionel-giles/downloads/sun-tzu_the-art-of-war_lionel-giles.epub?source=download" "$CACHE/dl/se-artofwar.epub"
get "$SE/lewis-carroll/alices-adventures-in-wonderland/john-tenniel/downloads/lewis-carroll_alices-adventures-in-wonderland_john-tenniel.azw3?source=download" "$CACHE/dl/se-alice.azw3"
get "https://www.cdc.gov/mmwr/volumes/72/wr/pdfs/mm7201-H.pdf" "$CACHE/dl/cdc-mmwr-2col.pdf"
get "$IA/phep-ve-sinh/Ph%C3%A9p%20v%E1%BB%87%20sinh.pdf" "$CACHE/dl/ia-phepvesinh-scan.pdf"
get "$IA/phep-ve-sinh/Ph%C3%A9p%20v%E1%BB%87%20sinh_djvu.txt" "$CACHE/dl/ia-phepvesinh-ocr.txt"
# Archive.org stores this filename in NFD.
get "$IA/bon-day-phep-toan_202509/Bo%CC%82%CC%89n%20da%CC%A3y%20Phe%CC%81p%20toa%CC%81n.pdf" "$CACHE/dl/ia-bondaypheptoan.pdf"

cp "$CACHE/dl/kieu.epub"          "$BOOKS/epub/01-truyenkieu-vi-verse.epub"
cp "$CACHE/dl/tatden.epub"        "$BOOKS/epub/02-tatden-vi.epub"
cp "$CACHE/dl/totam.epub"         "$BOOKS/epub/03-totam-vi-partial.epub"
cp "$CACHE/dl/g11-images-3.epub"  "$BOOKS/epub/04-alice-en-epub3-images.epub"
cp "$CACHE/dl/g1342.epub"         "$BOOKS/epub/05-pride-en-epub2.epub"
cp "$CACHE/dl/se-artofwar.epub"   "$BOOKS/epub/06-artofwar-en-standardebooks.epub"
cp "$CACHE/dl/lucvantien.epub"    "$BOOKS/epub/07-lucvantien-vi-nearly-empty.epub"
cp "$CACHE/dl/g11.mobi"           "$BOOKS/mobi/01-alice-en-mobi6.mobi"
cp "$CACHE/dl/se-alice.azw3"      "$BOOKS/mobi/02-alice-en-kf8.azw3"
cp "$CACHE/dl/cdc-mmwr-2col.pdf"  "$BOOKS/pdf/02-cdc-mmwr-en-2col.pdf"
cp "$CACHE/dl/ia-phepvesinh-scan.pdf" "$BOOKS/pdf/03-phepvesinh-vi-scan.pdf"
cp "$CACHE/dl/ia-bondaypheptoan.pdf"  "$BOOKS/pdf/06-bondaypheptoan-vi-scan-ocr-layer.pdf"
cp "$CACHE/dl/ia-phepvesinh-ocr.txt"  "$BOOKS/reference/03-phepvesinh-archive-ocr.txt"

# TXT (UTF-8, Windows-1258), DOCX and HTML sources for the generated PDFs.
python -E "$ROOT/testdata/tools/gen_testdata.py" "$CACHE/dl" "$BOOKS" "$CACHE/html"

CHROME="${CHROME:-}"
for c in "/c/Program Files/Google/Chrome/Application/chrome.exe" "$(command -v google-chrome || true)" "$(command -v chromium || true)"; do
  [ -z "$CHROME" ] && [ -n "$c" ] && [ -x "$c" ] && CHROME="$c"
done
pdf() { # html-name pdf-name
  "$CHROME" --headless=new --disable-gpu --no-pdf-header-footer --user-data-dir="$CACHE/chrome-profile" \
    --print-to-pdf="$BOOKS/pdf/$2" "file:///$CACHE/html/$1"
}
pdf 01-tatden-nfc.html 01-tatden-vi-text.pdf
pdf 04-tatden-nfd.html 04-tatden-vi-nfd-header-footer.pdf
pdf 05-totam-2col.html 05-totam-vi-2col.pdf

echo "Done: $BOOKS"
