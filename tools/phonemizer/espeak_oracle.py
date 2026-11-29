"""espeak-ng phonemes exactly as Piper computes them (dev-only oracle, never shipped).

Usage: venv/Scripts/python.exe espeak_oracle.py "text" ...       -> one line per input
       venv/Scripts/python.exe espeak_oracle.py --file words.txt -> word<TAB>phonemes per line
"""
import ctypes
import re
import sys
import unicodedata

import espeakng_loader

sys.stdout.reconfigure(encoding="utf-8")
lib = ctypes.cdll.LoadLibrary(espeakng_loader.get_library_path())
lib.espeak_Initialize.argtypes = [ctypes.c_int, ctypes.c_int, ctypes.c_char_p, ctypes.c_int]
lib.espeak_SetVoiceByName.argtypes = [ctypes.c_char_p]
lib.espeak_TextToPhonemes.argtypes = [ctypes.POINTER(ctypes.c_void_p), ctypes.c_int, ctypes.c_int]
lib.espeak_TextToPhonemes.restype = ctypes.c_char_p

AUDIO_OUTPUT_SYNCHRONOUS = 0x02
espeakCHARS_UTF8 = 1
espeakPHONEMES_IPA = 0x02
assert lib.espeak_Initialize(AUDIO_OUTPUT_SYNCHRONOUS, 0, espeakng_loader.get_data_path().encode(), 0) > 0
assert lib.espeak_SetVoiceByName(b"vi") == 0



def phonemize_clause(text: str) -> str:
    buf = ctypes.create_string_buffer(unicodedata.normalize("NFC", text).encode("utf-8"))
    ptr = ctypes.c_void_p(ctypes.addressof(buf))
    out = []
    while ptr.value:
        ph = lib.espeak_TextToPhonemes(ctypes.byref(ptr), espeakCHARS_UTF8, espeakPHONEMES_IPA)
        if ph:
            out.append(ph.decode("utf-8"))
    return " ".join(x.strip() for x in out if x.strip())


PUNCT = re.compile(r"([,.!?:;])")


def phonemize(text: str) -> str:
    """Like piper-phonemize: phonemes per clause, clause punctuation kept; returned in NFD."""
    parts = PUNCT.split(text)
    out = []
    for i in range(0, len(parts), 2):
        clause = parts[i].strip()
        phonemes = phonemize_clause(clause) if clause else ""
        if phonemes:
            out.append(phonemes)
        if i + 1 < len(parts):
            if out:
                out[-1] += parts[i + 1]
    return unicodedata.normalize("NFD", " ".join(out))


if __name__ == "__main__":
    args = sys.argv[1:]
    if args and args[0] == "--file":
        for line in open(args[1], encoding="utf-8"):
            w = line.strip()
            if w:
                print(f"{w}\t{phonemize(w)}")
    else:
        for a in args:
            print(phonemize(a))
