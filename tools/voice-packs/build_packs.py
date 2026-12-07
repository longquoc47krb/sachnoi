#!/usr/bin/env python3
"""Builds the voice packs the app offers for download.

Reads the voice folders installed on a phone (or a local copy of them), and writes
  dist/voice-packs/<asset files>   what is uploaded to the GitHub release
  voices/catalog.json              the list the app reads (committed to the repo)

Run (the phone connected with adb, or --src pointing at a copy of the `voices` folder):
  python -I -X utf8 tools/voice-packs/build_packs.py --pull
  python -I -X utf8 tools/voice-packs/build_packs.py --src D:/some/copy/of/voices

Files of one voice that are byte-identical to those of another (same SHA-256) are uploaded once and
both entries point at the same asset. Names and licences are in PACKS below: edit them there.
"""
import argparse
import hashlib
import json
import shutil
import subprocess
import sys
from pathlib import Path

REPO = "longquoc47krb/sachnoi"
TAG = "voices-v1"
ADB_VOICES = "/sdcard/Android/data/app.sachnoi/files/voices"
ROOT = Path(__file__).resolve().parents[2]

LICENSE = "Chưa rõ giấy phép: giọng do người dùng cung cấp, chỉ dùng cho mục đích cá nhân"

# dir -> (display name, short note). A "(nam)" / "(nữ)" tag in the name sets the voice's gender in the app.
PACKS = {
    "user-nhat-chat-luong-cao-nam": ("Nhật - chất lượng cao (nam)", "Bản chất lượng cao, nặng: máy yếu có thể đọc chậm hơn tốc độ nghe."),
    "user-bo-5-giong-csa-4-nu-1-nam": ("CSA · Bộ 5 giọng (4 nữ, 1 nam)", "Một mô hình, năm giọng: Ngọc Lan, Minh Anh, Quang Huy, Thu Hà, Yến Nhi."),
    "user-vi-vn-csa-voice-piper-v3-medium": ("CSA · Giọng đơn (v3 medium)", ""),
    "user-vi-vn-ban-mai-medium": ("Ban Mai (nữ) · medium", ""),
    "user-vi-vn-ngoc-ngan-medium": ("Ngọc Ngân · medium", ""),
    "user-ban-mai": ("Ban Mai (nữ) · NghiTTS", ""),
    "user-chieu-thanh": ("Chiều Thanh (nữ) · NghiTTS", ""),
    "user-duy-onyx-moi": ("Duy Onyx mới (nam) · NghiTTS", ""),
    "user-duy-oryx": ("Duy Oryx (nam) · NghiTTS", ""),
    "user-lac-phi": ("Lạc Phi (nữ) · NghiTTS", ""),
    "user-mai-phuong": ("Mai Phương (nữ) · NghiTTS", ""),
    "user-manh-dung": ("Mạnh Dũng (nam) · NghiTTS", ""),
    "user-minh-khang": ("Minh Khang (nam) · NghiTTS", ""),
    "user-minh-quang": ("Minh Quang (nam) · NghiTTS", ""),
    "user-my-tam": ("Mỹ Tâm (nữ) · NghiTTS", ""),
    "user-my-tam-real": ("Mỹ Tâm thật (nữ) · NghiTTS", ""),
    "user-ngoc-huyen-moi": ("Ngọc Huyền mới (nữ) · NghiTTS", ""),
    "user-ngoc-ngan": ("Ngọc Ngân · NghiTTS", ""),
    "user-phuong-trang": ("Phương Trang (nữ) · NghiTTS", ""),
    "user-tai-an": ("Tài An (nam) · NghiTTS", ""),
    "user-thanh-phuong-viettel": ("Thanh Phương Viettel (nữ) · NghiTTS", ""),
    "user-thien-tam": ("Thiện Tâm · NghiTTS", ""),
    "user-tran-thanh": ("Trấn Thành (nam) · NghiTTS", ""),
    "user-viet-thao": ("Việt Thảo (nam) · NghiTTS", ""),
    "user-adam": ("Adam (nam) · NghiTTS", ""),
    "user-bao-han-nu": ("Bảo Hân (nữ)", ""),
    "user-duy-oryx-nam": ("Duy Oryx (nam) · medium", ""),
    "user-gia-hieu-nam": ("Gia Hiếu (nam)", ""),
    "user-lac-phi-nu": ("Lạc Phi (nữ) · medium", ""),
    "user-lo-lem-nu": ("Lọ Lem (nữ)", ""),
    "user-mai-linh-nu": ("Mai Linh (nữ)", ""),
    "user-manh-dung-nam": ("Mạnh Dũng (nam) · medium", ""),
    "user-minh-khang-nam": ("Minh Khang (nam) · medium", ""),
    "user-minh-quang-nam": ("Minh Quang (nam) · medium", ""),
    "user-ngoc-ngan-nam": ("Ngọc Ngân (nam) · medium", ""),
    "user-viet-thao-nam": ("Việt Thảo (nam) · medium", ""),
    "user-quoc-khanh": ("Quốc Khánh (nam)", ""),
    "user-quynh-trang": ("Quỳnh Trang (nữ)", ""),
    "user-tuong-vy": ("Tường Vy (nữ)", ""),
    "user-yen-nhi": ("Yến Nhi (nữ)", ""),
}

HEAVY = {"user-nhat-chat-luong-cao-nam"}  # the "high" model: more memory and CPU
SKIP = {".complete"}


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def pull(dst: Path) -> None:
    dst.mkdir(parents=True, exist_ok=True)
    out = subprocess.run(
        ["adb", "shell", f"ls {ADB_VOICES}"], capture_output=True, text=True, check=True
    ).stdout.split()
    for name in out:
        if name.startswith(".") or (dst / name).exists():
            continue
        print("pull", name, flush=True)
        subprocess.run(["adb", "pull", f"{ADB_VOICES}/{name}", str(dst / name)], check=True, capture_output=True)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", type=Path, help="folder holding the voice folders")
    ap.add_argument("--pull", action="store_true", help="pull them from the phone with adb first")
    ap.add_argument("--out", type=Path, default=ROOT / "dist" / "voice-packs")
    ap.add_argument("--catalog", type=Path, default=ROOT / "voices" / "catalog.json")
    args = ap.parse_args()
    src = args.src or ROOT / "dist" / "voices-src"
    if args.pull:
        pull(src)
    args.out.mkdir(parents=True, exist_ok=True)

    base = f"https://github.com/{REPO}/releases/download/{TAG}"
    assets: dict[str, str] = {}  # sha256 -> asset file name already written
    voices = []
    missing = []
    for dir_name, (name, note) in PACKS.items():
        d = src / dir_name
        if not d.is_dir():
            missing.append(dir_name)
            continue
        files = []
        for f in sorted(d.iterdir()):
            if not f.is_file() or f.name in SKIP or f.name.startswith("."):
                continue
            digest = sha256(f)
            asset = assets.get(digest)
            if asset is None:
                asset = f"{dir_name}__{f.name}".replace(" ", "_")
                shutil.copyfile(f, args.out / asset)
                assets[digest] = asset
            files.append({"name": f.name, "url": f"{base}/{asset}", "size": f.stat().st_size, "sha256": digest})
        size_mb = sum(x["size"] for x in files) / 1048576
        heavy = dir_name in HEAVY
        voices.append(
            {
                "dir": dir_name,
                "name": name,
                "description": ("Giọng neural chạy hoàn toàn trên máy. " + note).strip(),
                "minRamGb": 6 if heavy else 4,
                "cores": 8 if heavy else 6,
                "license": LICENSE,
                "commercial": False,
                "files": files,
            }
        )
        print(f"{dir_name}: {size_mb:.1f} MB, {len(files)} files")
    extra = sorted(p.name for p in src.iterdir() if p.is_dir() and p.name not in PACKS and not p.name.startswith("."))
    args.catalog.parent.mkdir(parents=True, exist_ok=True)
    args.catalog.write_text(json.dumps({"version": 1, "voices": voices}, ensure_ascii=False, indent=2) + "\n", encoding="utf8")
    total = sum(p.stat().st_size for p in args.out.iterdir()) / 1048576
    print(f"\n{len(voices)} voices, {len(assets)} distinct files, {total:.0f} MB to upload -> {args.out}")
    print(f"catalog -> {args.catalog}")
    if missing:
        print("not found in the source:", ", ".join(missing))
    if extra:
        print("in the source but not in PACKS (add a name to include them):", ", ".join(extra))
    return 0


if __name__ == "__main__":
    sys.exit(main())
