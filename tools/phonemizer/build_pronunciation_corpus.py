"""Builds the Vietnamese pronunciation test corpus (testdata/tts/vietnamese/*.json).

  python -I -X utf8 tools/phonemizer/build_pronunciation_corpus.py

Words come only from real text (the golden sentences taken from books, the TTS sample texts) and
from hand-picked hard words; nothing is made by combining onsets, rhymes and tones at random.
"expected" is the phoneme string espeak-ng (voice vi) gives, read from the syllable table: the
Piper voices were trained on exactly that, so it is the reference the app must reproduce.
Run again after changing the word lists or the table; the Kotlin test
(PronunciationCorpusTest) checks the app against these files.
"""
import json
import os
import re
import sys
import unicodedata

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
TABLE = os.path.join(ROOT, "text/phonemizer-vi/src/main/resources/app/sachnoi/text/phonemizer/vi_syllables.tsv")
GOLDEN = os.path.join(ROOT, "text/phonemizer-vi/src/test/resources/phonemizer-golden.txt")
SAMPLES = [os.path.join(ROOT, "testdata", f) for f in ("tts-qa-vi.txt", "tts-sample-vi.txt")]
OUT = os.path.join(ROOT, "testdata/tts/vietnamese")

TONE_MARKS = {"\u0300": "huyền", "\u0301": "sắc", "\u0309": "hỏi", "\u0303": "ngã", "\u0323": "nặng"}
VOWELS = set("aăâeêioôơuưy")
ONSETS = sorted(["b", "c", "ch", "d", "đ", "g", "gh", "gi", "h", "k", "kh", "l", "m", "n", "ng", "ngh", "nh",
                 "p", "ph", "qu", "r", "s", "t", "th", "tr", "v", "x"], key=len, reverse=True)
FINALS = ("ch", "ng", "nh", "c", "m", "n", "p", "t")

# Hand-picked from the task (section 3) — real words only.
DIFFICULT = """người cười mười cưỡi hươu rượu bướu khướu nguyễn nhuyễn quyển chuyển khuỷu khuỵu khuya
huých huỵch khuỵch ngoằn ngoắt ngoặc ngoèo nghiêng nghiễm nghiệt mượn lượn lượm đượm muỗi chuỗi duỗi
đuổi tưởng thưởng trưởng dưỡng""".split()
VOWEL_WORDS = "an ăn ân am ăm âm ang ăng âng on ôn ơn ong ông ung ưng en ên em êm".split()
RHYME_WORDS = """kia tiên khuya yên mua muôn mưa mương hai hay mây cao cau câu kêu
heo hiu chiều yêu đôi tôi mới túi gửi cứu rượu tuổi mười hoa hoặc khoe ngoài xoay ngoéo huệ
thuý khuya chuyện tuyết huynh huých""".split()
CONSONANT_WORDS = """ba ca cha da đa ga ghi gia ha kê kha la ma na nga nghe nha pin pha qua ra sa ta tha tra va xa""".split()
FINAL_WORDS = "cam can cang canh cám cán cáng cánh cáp cát các cách bát bác bách mắt mắc nước".split()
TONE_SETS = [
    "ma mà má mả mã mạ".split(),
    "ba bà bá bả bã bạ".split(),
    "mơ mờ mớ mở mỡ mợ".split(),
]
MINIMAL_PAIRS = [
    ("nghỉ", "nghĩ", "hỏi/ngã"), ("sửa", "sữa", "hỏi/ngã"), ("chửa", "chữa", "hỏi/ngã"),
    ("ngả", "ngã", "hỏi/ngã"), ("nửa", "nữa", "hỏi/ngã"), ("bảo", "bão", "hỏi/ngã"),
    ("vẻ", "vẽ", "hỏi/ngã"), ("cổ", "cỗ", "hỏi/ngã"),
    ("an", "ăn", "a/ă"), ("ăn", "ân", "ă/â"), ("am", "ăm", "a/ă"), ("ăm", "âm", "ă/â"),
    ("ang", "ăng", "a/ă"), ("on", "ôn", "o/ô"), ("ôn", "ơn", "ô/ơ"), ("ong", "ông", "o/ô"),
    ("ung", "ưng", "u/ư"), ("en", "ên", "e/ê"), ("em", "êm", "e/ê"),
    ("cam", "can", "-m/-n"), ("can", "cang", "-n/-ng"), ("cang", "canh", "-ng/-nh"),
    ("cáp", "cát", "-p/-t"), ("cát", "các", "-t/-c"), ("các", "cách", "-c/-ch"),
    ("mắt", "mắc", "-t/-c"), ("bát", "bác", "-t/-c"), ("bác", "bách", "-c/-ch"),
    ("mà", "mạ", "huyền/nặng"), ("má", "ma", "sắc/ngang"),
    ("lo", "no", "l/n"), ("ta", "tha", "t/th"),
    ("ba", "pha", "b/ph"),
]
# Pairs that espeak-ng (and so the voices) say the same in Northern speech: not errors.
SAME_IN_NORTH = [("ra", "da", "r/d (Bắc)"), ("da", "gia", "d/gi (Bắc)"), ("tre", "che", "tr/ch (Bắc)"),
                 ("sa", "xa", "s/x (Bắc)")]
SENTENCES = [
    "Nguyễn ngồi bên cửa sổ, ngắm nhìn những cánh bướm đang bay lượn trên khu vườn.",
    "Buổi trưa, những tia nắng xuyên qua hàng cây, chiếu xuống mặt nước lấp lánh.",
    "Người trưởng làng mỉm cười, nhẹ nhàng kể lại những câu chuyện từ thuở xa xưa.",
    "Con hươu bước qua những bụi cây ngoằn ngoèo, rồi khuất dần sau sườn núi.",
    "Cậu bé khuỵu chân, chống khuỷu tay xuống đất và cố gắng đứng dậy.",
    "Những suy nghĩ ngổn ngang khiến cô trằn trọc suốt cả đêm.",
    "Mẹ bảo rằng sữa vẫn còn trong tủ lạnh, nhưng chiếc bình đã bị vỡ.",
]


def load_table():
    table = {}
    with open(TABLE, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or "\t" not in line:
                continue
            k, v = line.rstrip("\n").split("\t", 1)
            table[k] = v
    return table


def analyse(word):
    """onset, rhyme (toneless), final, tone of a lower-case NFC syllable."""
    d = unicodedata.normalize("NFD", word)
    tone = next((TONE_MARKS[c] for c in d if c in TONE_MARKS), "ngang")
    bare = unicodedata.normalize("NFC", "".join(c for c in d if c not in TONE_MARKS))
    onset = ""
    for o in ONSETS:
        if bare.startswith(o) and len(bare) > len(o) and bare[len(o)] in VOWELS:
            onset = o
            break
    if onset == "gi" and bare[2:3] and bare[2] not in VOWELS:
        onset = "g"
    rhyme = bare[len(onset):]
    final = next((f for f in FINALS if rhyme.endswith(f) and len(rhyme) > len(f)), "")
    nucleus = rhyme[: len(rhyme) - len(final)]
    return {"onset": onset or "∅", "rhyme": rhyme, "nucleus": nucleus, "final": final or "∅", "tone": tone}


def real_words():
    text = []
    with open(GOLDEN, encoding="utf-8") as f:
        text += [l.split(" ⇒ ")[0] for l in f if " ⇒ " in l]
    for p in SAMPLES:
        with open(p, encoding="utf-8") as f:
            text.append(f.read())
    words = set()
    for t in text:
        for w in re.findall(r"[^\W\d_]+", unicodedata.normalize("NFC", t)):
            words.add(w.lower())
    return words


def case(table, word, group, **extra):
    return {"text": word, "group": group, "expected": table.get(word), **analyse(word), **extra}


def write(name, cases):
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, name), "w", encoding="utf-8", newline="\n") as f:
        json.dump(cases, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(f"{name}: {len(cases)}")
    return len(cases)


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    table = load_table()
    def syllable_like(w):
        d = unicodedata.normalize("NFD", w)
        return any(c in VOWELS for c in unicodedata.normalize("NFC", "".join(x for x in d if x not in TONE_MARKS))) \
            and sum(c in TONE_MARKS for c in d) <= 1 and analyse(w)["nucleus"] != ""
    words = sorted(w for w in real_words() if w in table and syllable_like(w) and re.fullmatch(r"[a-zđàáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ]+", w))
    info = {w: analyse(w) for w in words}
    total = 0
    total += write("vowels.json", [case(table, w, "nguyên âm đơn " + info[w]["nucleus"]) for w in words
                                    if len(info[w]["nucleus"]) == 1] +
                   [case(table, w, "nguyên âm đơn (từ đề bài)") for w in VOWEL_WORDS])
    total += write("complex_rhymes.json", [case(table, w, "vần " + info[w]["rhyme"]) for w in words
                                           if len(info[w]["nucleus"]) > 1] +
                   [case(table, w, "vần phức (từ đề bài)") for w in RHYME_WORDS])
    total += write("consonants.json", [case(table, w, "phụ âm đầu " + info[w]["onset"]) for w in words] +
                   [case(table, w, "phụ âm đầu (từ đề bài)") for w in CONSONANT_WORDS])
    total += write("final_consonants.json", [case(table, w, "phụ âm cuối " + info[w]["final"]) for w in words
                                             if info[w]["final"] != "∅"] +
                   [case(table, w, "phụ âm cuối (từ đề bài)") for w in FINAL_WORDS])
    total += write("tones.json", [case(table, w, "thanh " + info[w]["tone"]) for w in words] +
                   [case(table, w, "bộ sáu thanh") for s in TONE_SETS for w in s])
    total += write("minimal_pairs.json",
                   [{"a": a, "b": b, "group": g, "mustDiffer": True,
                     "expectedA": table.get(a), "expectedB": table.get(b)} for a, b, g in MINIMAL_PAIRS] +
                   [{"a": a, "b": b, "group": g, "mustDiffer": False,
                     "expectedA": table.get(a), "expectedB": table.get(b)} for a, b, g in SAME_IN_NORTH])
    total += write("difficult_words.json", [case(table, w, "từ khó") for w in DIFFICULT])
    nfc = "Nguyễn ngồi bên cửa sổ"
    total += write("unicode_cases.json", [
        {"text": unicodedata.normalize("NFD", nfc), "sameAs": nfc, "group": "NFD (dấu tách rời)"},
        {"text": "Ngư\u00adời ta", "sameAs": "Người ta", "group": "gạch nối mềm U+00AD trong từ (PDF)"},
        {"text": "Ngư\u200bời ta", "sameAs": "Người ta", "group": "khoảng trắng rộng 0 U+200B trong từ"},
        {"text": "Ngư\u200dời ta", "sameAs": "Người ta", "group": "ZWJ U+200D trong từ"},
        {"text": "Ngư\u200cời ta", "sameAs": "Người ta", "group": "ZWNJ U+200C trong từ"},
        {"text": "Ngư\u2060ời ta", "sameAs": "Người ta", "group": "word joiner U+2060 trong từ"},
        {"text": "\ufeffNgười ta", "sameAs": "Người ta", "group": "BOM U+FEFF đầu dòng"},
        {"text": "Ðại học", "sameAs": "Đại học", "group": "Ð Latin (U+00D0) thay Đ"},
        {"text": "nga\u0341 ba", "sameAs": "ngá ba", "group": "dấu sắc kiểu cũ U+0341"},
        {"text": "hoà bình", "sameAs": "hòa bình", "group": "bỏ dấu kiểu mới/cũ (oà/òa)"},
        {"text": "thuỷ thủ", "sameAs": "thủy thủ", "group": "bỏ dấu kiểu mới/cũ (uỷ/ủy)"},
        {"text": "NGƯỜI TRƯỞNG LÀNG", "sameAs": "người trưởng làng", "group": "chữ hoa"},
        {"text": "qúa", "sameAs": "quá", "group": "dấu đặt sai trên u của qu"},
        {"text": "gịa", "sameAs": "giạ", "group": "dấu đặt sai trên i của gi"},
    ])
    total += write("sentences.json", [{"text": s, "group": "câu thực tế"} for s in SENTENCES])
    with open(SAMPLES[0], encoding="utf-8") as f:
        passages = [l.strip() for l in f if l.strip()]
    total += write("audiobook_passages.json", [{"text": p, "group": "đoạn sách"} for p in passages])
    print(f"total cases: {total}")


if __name__ == "__main__":
    main()
