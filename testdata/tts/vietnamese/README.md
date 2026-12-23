# Vietnamese pronunciation: audit and test corpus

## Pipeline (Piper voice)

Book text → `UnicodeNormalizer` (NFC, Ð→Đ, invisible characters) → `VietnameseNormalizer`
(numbers, dates, abbreviations, Roman numerals) → `SentenceSplitter` / prosody →
`VietnamesePhonemizer` (syllable table) → phoneme IDs (`SherpaPiperEngine`, the voice's `tokens.txt`)
→ VITS (sherpa-onnx) → playback at the model's own sample rate.

The text shown in the reader is never changed; only the copy sent to the voice is normalized.

## Root cause analysis (2026-12)

| Step | Checked | Result |
|---|---|---|
| Unicode | NFD, old/new tone placement (hòa/hoà, thủy/thuỷ), Ð, U+0341, capitals | OK |
| Unicode | soft hyphen, zero-width space, ZWJ/ZWNJ, word joiner, BOM **inside a word** | **Bug, fixed**: "Ngư\u00ADời" was read as two wrong syllables |
| Spelling | tone mark on the wrong vowel ("qúa", "gịa") | **Bug, fixed**: the word was spelled letter by letter |
| Phonemizer | 1,690 real syllables from books: phonemes, tone sign, no spelling | All identical to espeak-ng |
| Phonemizer | 498 golden book sentences | Exactly the same as espeak-ng (unchanged by the fixes) |
| Tones | each tone gets one sign (sắc ɜ, huyền 2, hỏi 4, ngã 5, nặng 6); ngang none | OK for every syllable |
| Contrasts | a/ă/â, o/ô/ơ, u/ư, e/ê, hỏi/ngã, huyền/nặng, -m/-n/-ng/-nh, -p/-t/-c/-ch, l/n, t/th, b/ph | All give different phonemes |
| Northern merges | r/d/gi, tr/ch, s/x | Same phonemes, as in Northern speech (not an error) |
| IDs | every phoneme the table produces exists in the voice's tokens | OK. Voices without the tone tokens 2/4/5/6 (old 25hours, vivos) are already hidden: they cannot say four of the six tones |
| Speed | `GenerationConfig.speed` (VITS length scale), at most 2× | Changes duration only, not pitch: tones keep their shape |
| Sample rate | AudioTrack uses the rate the model returns | OK |

**Conclusion.** For correctly written text the phoneme string is exactly what the voices were trained
on (espeak-ng, voice `vi`). The text side cannot make a voice say a vowel or tone better than its
training taught it: a voice that still sounds "foreign" on these words does so in the acoustic model
(VITS weights and training data), not in the app. Rewriting words into other spellings to force
sounds would break the match with training and is not done.

## Files

- `*.json`: 6,187 cases built by `tools/phonemizer/build_pronunciation_corpus.py` from real text only
  (book sentences, sample texts, the hard words of the task). `expected` = espeak-ng phonemes.
- `listening-test-vi.txt`: the sentences, tone sets and hard words to listen to.
- Test: `PronunciationCorpusTest` (`./gradlew :text:normalizer-vi:test`) writes
  `text/normalizer-vi/build/reports/pronunciation/report.tsv`: input, normalized text, phonemes,
  phoneme IDs, result. These are **technical** checks. Whether it sounds right is judged by ear.

## Debugger

```
./gradlew :text:phonemizer-vi:test --tests '*PronunciationDiagnosticsTest*' --rerun -Dpron.file=<utf-8 file>
```

Prints, per word, the code points, onset, rhyme, tone, phonemes and whether it is a known syllable
(`PronunciationDiagnostics`).

## Listening test (WAV)

Push the sample and run the on-device benchmark, which writes one WAV per voice:

```
adb push testdata/tts/vietnamese/listening-test-vi.txt /sdcard/Android/data/app.sachnoi/files/
adb shell am instrument -w -e class app.sachnoi.poc.PiperBenchmarkTest -e sample listening-test-vi.txt app.sachnoi.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/app.sachnoi/files/reports/piper-wav
```

## If a voice still mispronounces

1. Confirm with the debugger that the phonemes are right (they are for real words).
2. Note the groups it says badly (for example hỏi/ngã, ươ, -ch) using the listening test.
3. Fix in the model: fine-tune from the voice's Piper checkpoint (`tools/voice-training`) with extra
   recordings stressing those groups, from the same speaker (male, Northern), phonemized with the same
   espeak-ng so the IDs stay compatible; keep part of the original data to avoid forgetting; export to
   ONNX and run this corpus plus a listening test again. With only an `.onnx` and no checkpoint,
   training restarts from a public Vietnamese checkpoint, which changes the voice.
4. A single word can be given another reading with the per-book pronunciation dictionary (⋮ › Từ điển).
