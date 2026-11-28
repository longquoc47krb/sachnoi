"""Build a blind listening test (MOS) from benchmark WAVs.

Inputs (pulled from the phone, see docs/poc/phase0-week3-results.md):
  <reports>/piper-wav/<voice>.wav            whole sample, sentences separated by 250 ms of exact zeros
  <reports>/android-tts-wav/<engine>/NN.wav  one file per sentence

Usage: python -E make_listening_test.py <reports_dir> <out_dir> [seed]
Writes <out_dir>/audio/A.wav..., <out_dir>/dap-an.csv (answer key, keep private)
and <out_dir>/excerpt.txt (the text that is read).
"""

import csv
import random
import sys
import wave
from pathlib import Path

import numpy as np

sys.stdout.reconfigure(encoding="utf-8")
REPORTS, OUT = Path(sys.argv[1]), Path(sys.argv[2])
SEED = int(sys.argv[3]) if len(sys.argv) > 3 else 20261128

# Sentence indexes in testdata/tts-sample-vi.txt (as split by SentenceSplitter).
EXCERPT = [2, 4, 5, 6, 8, 9, 10, 14, 15]
GAP_S = 0.4
TARGET_DBFS = -20.0

SYSTEMS = {
    "Piper vais1000-medium (fp32)": ("piper", "vits-piper-vi_VN-vais1000-medium"),
    "Piper vais1000-medium (int8)": ("piper", "vits-piper-vi_VN-vais1000-medium-int8"),
    "Piper 25hours_single-low (fp32)": ("piper", "vits-piper-vi_VN-25hours_single-low"),
    "Piper 25hours_single-low (int8)": ("piper", "vits-piper-vi_VN-25hours_single-low-int8"),
    "Piper vivos-x_low (fp32)": ("piper", "vits-piper-vi_VN-vivos-x_low"),
    "Piper vivos-x_low (int8)": ("piper", "vits-piper-vi_VN-vivos-x_low-int8"),
    "Google TTS vi-vn-x-vid-local": ("google", "com.google.android.tts"),
}


def read_wav(path: Path) -> tuple[np.ndarray, int]:
    with wave.open(str(path)) as w:
        assert w.getsampwidth() == 2, f"{path}: expected 16-bit"
        rate, channels = w.getframerate(), w.getnchannels()
        data = np.frombuffer(w.readframes(w.getnframes()), dtype="<i2").astype(np.float32) / 32768
    if channels > 1:
        data = data.reshape(-1, channels).mean(axis=1)
    return data, rate


def split_on_exact_silence(x: np.ndarray, rate: int) -> list[np.ndarray]:
    """Split where >= 240 ms of exact zeros occur (the gaps the benchmark inserted)."""
    min_run = int(rate * 0.24)
    zero = x == 0
    segments, start, i, n = [], 0, 0, len(x)
    while i < n:
        if zero[i]:
            j = i
            while j < n and zero[j]:
                j += 1
            if j - i >= min_run:
                if i > start:
                    segments.append(x[start:i])
                start = j
            i = j
        else:
            i += 1
    if start < n and np.any(x[start:] != 0):
        segments.append(x[start:])
    return segments


def sentences_for(kind: str, name: str) -> tuple[list[np.ndarray], int]:
    if kind == "piper":
        x, rate = read_wav(REPORTS / "piper-wav" / f"{name}.wav")
        segs = split_on_exact_silence(x, rate)
        assert len(segs) == 33, f"{name}: expected 33 sentences, got {len(segs)}"
        return [segs[i] for i in EXCERPT], rate
    clips, rate = [], None
    for i in EXCERPT:
        x, r = read_wav(REPORTS / "android-tts-wav" / name / f"{i:02d}.wav")
        rate = rate or r
        assert r == rate
        clips.append(x)
    return clips, rate


def trim(x: np.ndarray, rate: int) -> np.ndarray:
    """Remove leading/trailing near-silence so every system gets the same gaps."""
    loud = np.flatnonzero(np.abs(x) > 0.01)
    if len(loud) == 0:
        return x
    pad = int(rate * 0.03)
    return x[max(0, loud[0] - pad) : loud[-1] + pad]


def normalize(x: np.ndarray) -> np.ndarray:
    rms = np.sqrt(np.mean(x**2))
    gain = 10 ** (TARGET_DBFS / 20) / max(rms, 1e-9)
    y = x * gain
    peak = np.max(np.abs(y))
    return y * (0.98 / peak) if peak > 0.98 else y


def write_wav(path: Path, x: np.ndarray, rate: int) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes((np.clip(x, -1, 1) * 32767).astype("<i2").tobytes())


def main() -> None:
    letters = [chr(ord("A") + i) for i in range(len(SYSTEMS))]
    names = list(SYSTEMS)
    random.Random(SEED).shuffle(names)
    rows = []
    for letter, system in zip(letters, names):
        kind, src = SYSTEMS[system]
        clips, rate = sentences_for(kind, src)
        gap = np.zeros(int(rate * GAP_S), dtype=np.float32)
        audio = np.concatenate([part for c in clips for part in (trim(c, rate), gap)])
        audio = normalize(audio)
        write_wav(OUT / "audio" / f"{letter}.wav", audio, rate)
        rows.append((letter, system, rate, f"{len(audio) / rate:.1f}"))
        print(f"{letter}: {len(audio) / rate:5.1f}s @ {rate} Hz")
    with open(OUT / "dap-an.csv", "w", newline="", encoding="utf-8-sig") as f:
        csv.writer(f).writerows([("mẫu", "hệ thống", "sample_rate", "giây"), *rows])

    sample = (Path(__file__).parents[1] / "tts-sample-vi.txt").read_text(encoding="utf-8")
    sys.path.insert(0, str(Path(__file__).parent))
    sentences = split_sentences(sample)
    (OUT / "excerpt.txt").write_text("\n".join(sentences[i] for i in EXCERPT) + "\n", encoding="utf-8")


def split_sentences(text: str) -> list[str]:
    """Rough mirror of SentenceSplitter, only used to print the excerpt text."""
    import re

    out = []
    for line in text.splitlines():
        line = line.strip()
        if not line:
            continue
        parts = re.split(r"(?:(?<=[.!?…][\"”])|(?<=[.!?…]))\s+(?=[\"“A-ZÀ-Ỹ])", line)
        out.extend(p.strip() for p in parts if p.strip())
    return out


if __name__ == "__main__":
    main()
