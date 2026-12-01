#!/usr/bin/env python3
"""Builds the compact English pronunciation list used by :text:english-vi.

    python tools/english/make_cmudict.py path/to/cmudict.dict

Source: https://github.com/cmusphinx/cmudict (BSD-2-Clause, notice kept in CMUDICT_LICENSE).
Keeps the first pronunciation of each plain word (letters and apostrophes) with its stress digits
(0 none, 1 primary, 2 secondary: used to read English with English phonemes), sorts by word, and writes "word<TAB>PHONES" lines, gzip-compressed.
"""
import gzip
import re
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / "text/english-vi/src/main/resources/app/sachnoi/text/english/cmudict.txt.gz"
WORD = re.compile(r"^[a-z][a-z']*$")

entries = {}
for line in open(sys.argv[1], encoding="utf-8"):
    line = line.split("#", 1)[0].strip()
    if not line:
        continue
    word, *phones = line.split()
    if "(" in word or not WORD.match(word) or word in entries:
        continue
    entries[word] = " ".join(phones)

body = "".join(f"{w}\t{entries[w]}\n" for w in sorted(entries))
OUT.write_bytes(gzip.compress(body.encode("utf-8"), compresslevel=9))
print(f"{len(entries)} words -> {OUT} ({OUT.stat().st_size / 1e6:.2f} MB)")
