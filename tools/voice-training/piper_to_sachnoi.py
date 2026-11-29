#!/usr/bin/env python3
"""Turns a Piper voice (model.onnx + model.onnx.json) into a .zip that Sách Nói can import.

    pip install onnx
    python tools/voice-training/piper_to_sachnoi.py vi_VN-ten-giong-medium.onnx

Writes vi_VN-ten-giong-medium.zip next to the model: the .onnx with the metadata sherpa-onnx
reads (model_type, comment=piper, sample_rate…) and tokens.txt built from phoneme_id_map, like
sherpa-onnx's own Piper conversion script. Voices that are already converted (a folder with
tokens.txt next to the .onnx, e.g. "vits-piper-…") only need zipping: pass the .onnx the same way.

The voice must use espeak `vi` phonemes with tone digits (like vi_VN-vais1000); others are refused,
because the app's phonemizer writes tones as digits and such a voice would read without tones.
"""
import json
import shutil
import sys
import tempfile
import zipfile
from pathlib import Path


def main() -> None:
    if len(sys.argv) != 2 or not sys.argv[1].endswith(".onnx"):
        sys.exit(__doc__)
    import onnx

    model_path = Path(sys.argv[1]).resolve()
    config_path = model_path.with_name(model_path.name + ".json")
    tokens_path = model_path.with_name("tokens.txt")

    with tempfile.TemporaryDirectory() as tmp:
        out_model = Path(tmp) / model_path.name
        shutil.copy(model_path, out_model)
        out_tokens = Path(tmp) / "tokens.txt"
        model = onnx.load(str(out_model))
        has_meta = any(p.key == "comment" and p.value == "piper" for p in model.metadata_props)

        if config_path.is_file():
            config = json.loads(config_path.read_text(encoding="utf-8"))
            id_map = config["phoneme_id_map"]
            # Unix line ends only: sherpa-onnx reads "0\r" as a broken id and exits (Windows text mode writes \r\n).
            with open(out_tokens, "w", encoding="utf-8", newline="\n") as f:
                for symbol, ids in id_map.items():
                    f.write(f"{symbol} {ids[0]}\n")
            if not has_meta:
                meta = {
                    "model_type": "vits",
                    "comment": "piper",
                    "language": (config.get("language") or {}).get("name_english", "Vietnamese"),
                    "voice": (config.get("espeak") or {}).get("voice", "vi"),
                    "has_espeak": 1,
                    "n_speakers": config.get("num_speakers", 1),
                    "sample_rate": (config.get("audio") or {}).get("sample_rate", 22050),
                }
                for k, v in meta.items():
                    p = model.metadata_props.add()
                    p.key, p.value = k, str(v)
                onnx.save(model, str(out_model))
                print("+ metadata sherpa-onnx")
        elif tokens_path.is_file() and has_meta:
            shutil.copy(tokens_path, out_tokens)
        else:
            sys.exit(f"Không thấy {config_path.name} (hoặc tokens.txt kèm model đã chuyển cho sherpa-onnx).")

        symbols = [line.rsplit(" ", 1)[0] for line in out_tokens.read_text(encoding="utf-8").splitlines() if line.strip()]
        missing = [d for d in "2456" if d not in symbols]
        if missing:
            sys.exit(f"✗ Giọng này không có ký hiệu thanh điệu {missing}: Sách Nói sẽ đọc mất dấu, không chuyển.")

        zip_path = model_path.with_suffix(".zip")
        with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
            z.write(out_model, model_path.name)
            z.write(out_tokens, "tokens.txt")
    print(f"✓ {zip_path} ({zip_path.stat().st_size / 1e6:.0f} MB) → Sách Nói → Giọng đọc → Thêm giọng từ file (.zip)")


if __name__ == "__main__":
    main()
