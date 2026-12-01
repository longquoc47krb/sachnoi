#!/usr/bin/env python3
"""Turns a Piper voice (model.onnx + model.onnx.json) into a .zip that Sách Nói can import.

    pip install onnx
    python tools/voice-training/piper_to_sachnoi.py vi_VN-ten-giong-medium.onnx
    python tools/voice-training/piper_to_sachnoi.py model.onnx --speakers "Ngọc Lan (nữ Bắc),Quang Huy (nam Bắc)"

Writes vi_VN-ten-giong-medium.zip next to the model: the .onnx with the metadata sherpa-onnx
reads (model_type, comment=piper, sample_rate…) and tokens.txt built from phoneme_id_map, like
sherpa-onnx's own Piper conversion script. Voices that are already converted (a folder with
tokens.txt next to the .onnx, e.g. "vits-piper-…") only need zipping: pass the .onnx the same way.

A multi-speaker model also gets speakers.txt ("<sid><TAB><name>" per line), so the app lists every
speaker as its own voice. Names come from --speakers (comma-separated, in speaker-id order), else
from the model's speaker_id_map, else "Giọng 1", "Giọng 2"…

The voice must use espeak `vi` phonemes with tone digits (like vi_VN-vais1000); others are refused,
because the app's phonemizer writes tones as digits and such a voice would read without tones.
"""
import argparse
import json
import shutil
import sys
import tempfile
import zipfile
from pathlib import Path


def speaker_names(config: dict, given: str | None) -> list[tuple[int, str]]:
    count = int(config.get("num_speakers") or 1)
    if count <= 1:
        return []
    names = [n.strip() for n in given.split(",")] if given else []
    by_id = {sid: key for key, sid in (config.get("speaker_id_map") or {}).items()}
    out = []
    for sid in range(count):
        if sid < len(names) and names[sid]:
            name = names[sid]
        elif sid in by_id and not by_id[sid].isdigit():
            name = by_id[sid]
        else:
            name = f"Giọng {sid + 1}"
        out.append((sid, name))
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("model", help="file .onnx của giọng Piper")
    parser.add_argument("--speakers", help="tên các giọng (model nhiều giọng), cách nhau bằng dấu phẩy, theo thứ tự speaker id")
    args = parser.parse_args()
    if not args.model.endswith(".onnx"):
        sys.exit(__doc__)
    import onnx

    model_path = Path(args.model).resolve()
    config_path = model_path.with_name(model_path.name + ".json")
    tokens_path = model_path.with_name("tokens.txt")

    with tempfile.TemporaryDirectory() as tmp:
        out_model = Path(tmp) / model_path.name
        shutil.copy(model_path, out_model)
        out_tokens = Path(tmp) / "tokens.txt"
        out_speakers = Path(tmp) / "speakers.txt"
        speakers: list[tuple[int, str]] = []
        model = onnx.load(str(out_model))
        has_meta = any(p.key == "comment" and p.value == "piper" for p in model.metadata_props)

        if config_path.is_file():
            config = json.loads(config_path.read_text(encoding="utf-8"))
            id_map = config["phoneme_id_map"]
            speakers = speaker_names(config, args.speakers)
            # Unix line ends only: sherpa-onnx reads "0\r" as a broken id and exits (Windows text mode writes \r\n).
            # One character per symbol: sherpa-onnx refuses "aɪ", "oʊ"… (English diphthongs that newer
            # Piper configs list) and the app would exit on them; its phonemizer never writes them.
            dropped = [symbol for symbol in id_map if len(symbol) != 1]
            with open(out_tokens, "w", encoding="utf-8", newline="\n") as f:
                for symbol, ids in id_map.items():
                    if len(symbol) == 1:
                        f.write(f"{symbol} {ids[0]}\n")
            if dropped:
                print("- bỏ ký hiệu nhiều ký tự (sherpa-onnx không đọc được): " + " ".join(dropped))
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
            # Same clean-up for a tokens.txt that came with the model ("<symbol> <id>"; " <id>" is the space).
            lines = [l for l in tokens_path.read_text(encoding="utf-8").replace("\r", "").split("\n") if l]
            kept = [l for l in lines if l.startswith(" ") or len(l.rsplit(" ", 1)[0]) == 1]
            with open(out_tokens, "w", encoding="utf-8", newline="\n") as f:
                f.write("".join(l + "\n" for l in kept))
        else:
            sys.exit(f"Không thấy {config_path.name} (hoặc tokens.txt kèm model đã chuyển cho sherpa-onnx).")

        symbols = [line.rsplit(" ", 1)[0] for line in out_tokens.read_text(encoding="utf-8").splitlines() if line.strip()]
        missing = [d for d in "2456" if d not in symbols]
        if missing:
            sys.exit(f"✗ Giọng này không có ký hiệu thanh điệu {missing}: Sách Nói sẽ đọc mất dấu, không chuyển.")

        if speakers:
            with open(out_speakers, "w", encoding="utf-8", newline="\n") as f:
                for sid, name in speakers:
                    f.write(f"{sid}\t{name}\n")
            print("+ " + ", ".join(f"{sid}: {name}" for sid, name in speakers))

        zip_path = model_path.with_suffix(".zip")
        with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
            z.write(out_model, model_path.name)
            z.write(out_tokens, "tokens.txt")
            if speakers:
                z.write(out_speakers, "speakers.txt")
    print(f"✓ {zip_path} ({zip_path.stat().st_size / 1e6:.0f} MB) -> Sách Nói -> Giọng đọc -> Thêm giọng từ file (.zip)")


if __name__ == "__main__":
    main()
