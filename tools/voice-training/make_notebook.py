#!/usr/bin/env python3
"""Generates SachNoi_voice_training.ipynb (Google Colab). Edit the cells here, then run:

    python tools/voice-training/make_notebook.py
"""
import json
from pathlib import Path

cells = []


def md(text: str) -> None:
    cells.append({"cell_type": "markdown", "metadata": {}, "source": text.strip("\n").splitlines(keepends=True)})


def code(text: str, title: str | None = None) -> None:
    meta = {"cellView": "form"} if title else {}
    cells.append(
        {
            "cell_type": "code",
            "execution_count": None,
            "metadata": meta,
            "outputs": [],
            "source": text.strip("\n").splitlines(keepends=True),
        }
    )


md(r"""
# Sách Nói — Train giọng đọc cá nhân (Piper, tiếng Việt)

Notebook này **train tiếp (fine-tune)** một giọng Piper tiếng Việt có sẵn bằng audio của bạn, rồi xuất file **.zip** để nhập vào app (*Giọng đọc → Thêm giọng từ file (.zip)*).

Giọng xuất phát mặc định lấy từ [`quangdung/Piper_checkpoint`](https://huggingface.co/quangdung/Piper_checkpoint): các giọng Việt (VITS medium, 22 050 Hz) đã train tiếp từ VAIS-1000 tới epoch ~4 800, có giọng nam (Gia Hiếu, Quốc Khánh) lẫn nữ. Xuất phát từ giọng đã nói tiếng Việt tốt và **gần giọng bạn** (cùng giới, giọng đọc tương tự) thì cần ít epoch hơn nhiều so với từ VAIS-1000.

**Cần có**
- Audio **một người đọc**, phòng yên tĩnh, không nhạc nền: tối thiểu 30–60 phút, tốt hơn 2–3 giờ.
- Google Drive còn trống ~3 GB (checkpoint, dữ liệu).
- Tài khoản **Hugging Face** đã bấm *Agree and access repository* ở trang [quangdung/Piper_checkpoint](https://huggingface.co/quangdung/Piper_checkpoint) (repo yêu cầu đăng nhập), và một **token** đọc (huggingface.co → Settings → Access Tokens → *Read*). Trong Colab: biểu tượng 🔑 (Secrets) → thêm `HF_TOKEN` = token, bật *Notebook access*. Chọn giọng gốc VAIS-1000 ở ô 1 thì không cần.
- **Chỉ dùng giọng của chính bạn, hoặc của người đã đồng ý bằng văn bản.**

**Cách dùng**
1. *Runtime → Change runtime type → **T4 GPU*** (hoặc GPU mạnh hơn nếu có).
2. Tạo thư mục `SachNoi-voice/raw` trong Google Drive, chép các file audio (wav/mp3/m4a/flac) vào.
   Nếu bạn **đã có** các đoạn đã cắt sẵn kèm lời: chép vào `SachNoi-voice/dataset/wavs/` và file `SachNoi-voice/dataset/metadata.csv` (mỗi dòng `ten_file.wav|Lời đọc`), rồi bỏ qua bước 3.
3. Chạy lần lượt từng ô (▶). Ở bước 4, **mở `metadata.csv` trên Drive và sửa lời** chỗ Whisper nghe sai: chất lượng giọng phụ thuộc nhiều vào lời đúng.
4. Bước 6 (train) chạy nhiều giờ. Colab miễn phí sẽ ngắt sau vài giờ: **chạy lại từ bước 1, 2, rồi bước 6** — train tự tiếp tục từ checkpoint đã lưu trên Drive.
5. Bước 7 tạo file `.zip` trong `SachNoi-voice/export/`. Tải về điện thoại và nhập vào app.

Vì sao train tiếp từ giọng có sẵn: giọng mới dùng **cùng bộ âm vị** (espeak `vi`, có số thanh điệu) mà app đọc được, và cần ít dữ liệu, ít giờ GPU hơn nhiều so với train từ đầu. Các giọng của `quangdung/Piper_checkpoint` đều train tiếp từ VAIS-1000 nên giữ nguyên bộ âm vị này (ô 5 kiểm tra lại trước khi train).
""")

code(r"""
#@title 1. Cấu hình { display-mode: "form" }
VOICE_NAME = "giong-cua-toi"  #@param {type:"string"}
#@markdown Thư mục làm việc trong Google Drive:
DRIVE_DIR = "/content/drive/MyDrive/SachNoi-voice"  #@param {type:"string"}
#@markdown Giọng xuất phát (nghe mẫu ở trang Hugging Face, chọn giọng **gần giọng bạn nhất**: cùng giới, cách đọc tương tự).
#@markdown Chỉ có tác dụng ở lần train đầu; đã có checkpoint trong `training/` thì train tiếp từ đó.
GIONG_GOC = "Gia Hiếu (nam)"  #@param ["Gia Hiếu (nam)", "Quốc Khánh (nam)", "Quỳnh Trang", "Tường Vy", "Yến Nhi", "Lọ Lem", "Mai Linh", "Bảo Hân", "Đa giọng gốc (epoch 4769)", "VAIS-1000 (không cần token)"]
#@markdown Số epoch tối đa. Xuất phát từ giọng đã train kỹ nên thường nghe được sau 50–200 epoch (nghe thử ở ô 7–8 rồi quyết định dừng):
MAX_EPOCHS = 300  #@param {type:"integer"}
#@markdown Batch size: 16 cho T4 (16 GB); 32 nếu GPU từ 24 GB.
BATCH_SIZE = 16  #@param {type:"integer"}
#@markdown Model Whisper để chép lời tự động (large-v3 chính xác nhất cho tiếng Việt):
WHISPER_MODEL = "large-v3"  #@param ["large-v3", "large-v3-turbo", "medium", "small"]
#@markdown Audio có nhạc nền / tiếng ồn: tách lấy riêng giọng nói trước khi chép lời (Demucs, bước 3b):
TACH_NHAC_NEN = False  #@param {type:"boolean"}

import os, re, unicodedata
VOICE_NAME = re.sub(r"[^a-z0-9-]+", "-", VOICE_NAME.lower()).strip("-") or "giong-cua-toi"
RAW_DIR = f"{DRIVE_DIR}/raw"
VOCALS_DIR = f"{DRIVE_DIR}/raw-vocals"          # voice separated from music (step 3b)
SOURCE_DIR = VOCALS_DIR if TACH_NHAC_NEN else RAW_DIR
DATASET_DIR = f"{DRIVE_DIR}/dataset"
WAVS_DIR = f"{DATASET_DIR}/wavs"
CSV_PATH = f"{DATASET_DIR}/metadata.csv"
CACHE_DIR = "/content/piper-cache"            # phonemes, trimmed audio (rebuilt each session)
RUN_DIR = f"{DRIVE_DIR}/training"             # checkpoints survive disconnects
CONFIG_PATH = f"{RUN_DIR}/config.json"
BASE_DIR = f"{DRIVE_DIR}/base"
# Starting checkpoints: file in quangdung/Piper_checkpoint (None: VAIS-1000 from rhasspy, no token).
BASE_FILES = {
    "Gia Hiếu (nam)": "Gia Hiếu/giahieu-epoch=0019.ckpt",
    "Quốc Khánh (nam)": "Quốc Khánh/quockhanh-epoch=0019.ckpt",
    "Quỳnh Trang": "Quỳnh Trang/quynhtrang-epoch=0019.ckpt",
    "Tường Vy": "Tường Vy/tuongvy-epoch=0019.ckpt",
    "Yến Nhi": "Yến Nhi/yennhi-epoch=0019.ckpt",
    "Lọ Lem": "Lọ Lem/lolem-epoch=0019.ckpt",
    "Mai Linh": "Mai Linh/mailinh-epoch=0019.ckpt",
    "Bảo Hân": "Bảo Hân/baohan-epoch=0019.ckpt",
    "Đa giọng gốc (epoch 4769)": "epoch%3D4769-step%3D919580.ckpt",
    "VAIS-1000 (không cần token)": None,
}
BASE_REPO = "quangdung/Piper_checkpoint"
BASE_FILE = BASE_FILES[GIONG_GOC]
BASE_SLUG = re.sub(r"[^a-z0-9]+", "-", unicodedata.normalize("NFD", GIONG_GOC.lower().replace("đ", "d")).encode("ascii", "ignore").decode()).strip("-")
BASE_CKPT = f"{BASE_DIR}/{BASE_SLUG}.ckpt" if BASE_FILE else f"{BASE_DIR}/vais1000-medium.ckpt"
BASE_CONFIG = f"{BASE_DIR}/quangdung-config.json" if BASE_FILE else f"{BASE_DIR}/vais1000-config.json"
EXPORT_DIR = f"{DRIVE_DIR}/export"
SAMPLE_RATE = 22050
os.environ.setdefault("PYTORCH_CUDA_ALLOC_CONF", "expandable_segments:True")
print("Giọng:", VOICE_NAME, "· xuất phát từ:", GIONG_GOC)
""", title="1")

code(r"""
#@title 2. Kết nối GPU và Google Drive { display-mode: "form" }
import subprocess
try:
    gpu = subprocess.run(["nvidia-smi", "--query-gpu=name,memory.total", "--format=csv,noheader"], capture_output=True, text=True)
    gpu_name = gpu.stdout.strip() if gpu.returncode == 0 else ""
except FileNotFoundError:
    gpu_name = ""  # no NVIDIA driver at all: a CPU runtime
if not gpu_name:
    print("✗ Máy chủ Colab này không có GPU (đang chạy CPU).")
    print("  • Runtime → Change runtime type → T4 GPU → Save, rồi chạy lại từ ô 1.")
    print("  • Nếu Colab báo 'Cannot connect to GPU backend': bản miễn phí đã hết hạn mức GPU tạm thời,")
    print("    chờ vài giờ (có khi tới một ngày) rồi thử lại, hoặc dùng Colab Pro.")
    raise SystemExit("Cần GPU để chép lời và train.")
print("GPU:", gpu_name)

from google.colab import drive
try:
    drive.mount("/content/drive", force_remount=True)
except ValueError:
    print("✗ Chưa kết nối được Google Drive. Chạy lại ô này và trong cửa sổ đăng nhập:")
    print("  1. chọn đúng tài khoản Google có thư mục SachNoi-voice;")
    print("  2. ở màn hình quyền bấm 'Select all' (tích hết các ô), rồi Continue.")
    print("  Cửa sổ không hiện: cho phép popup và cookie bên thứ ba cho colab.research.google.com.")
    print("  Vẫn lỗi: Runtime → Disconnect and delete runtime, rồi chạy lại từ ô 1.")
    raise
for d in (RAW_DIR, VOCALS_DIR, WAVS_DIR, RUN_DIR, BASE_DIR, EXPORT_DIR, CACHE_DIR):
    os.makedirs(d, exist_ok=True)
print("Thư mục làm việc:", DRIVE_DIR)
""", title="2")

code(r"""
#@title 3. Cài Piper (train) và công cụ { display-mode: "form" }
#@markdown Mất khoảng 5–10 phút mỗi phiên Colab. Thanh tiến độ hiện bước đang cài.
import glob, subprocess, sys, zipfile
from tqdm.auto import tqdm
PIPER_VERSION = "1.8.0"
PIPER_DIR = "/content/piper1-gpl"
os.chdir("/content")

def sh(cmd, cwd="/content"):
    r = subprocess.run(cmd, shell=True, cwd=cwd, capture_output=True, text=True)
    if r.returncode != 0:
        print(r.stdout[-3000:], r.stderr[-3000:])
        raise SystemExit(f"✗ Lỗi khi chạy: {cmd}")
    return r.stdout.strip()

def prebuilt_espeakbridge():
    # espeakbridge (C, espeak-ng linked in) is not built by the editable install and its own build is
    # fragile on Colab: take the prebuilt one, and its espeak-ng-data, from the PyPI wheel of the same version.
    sh(f'python3 -m pip download -q --no-deps "piper-tts=={PIPER_VERSION}" -d /content/piper-wheel')
    with zipfile.ZipFile(glob.glob("/content/piper-wheel/piper_tts-*.whl")[0]) as z:
        for name in z.namelist():
            if name == "piper/espeakbridge.so" or name.startswith("piper/espeak-ng-data/"):
                z.extract(name, f"{PIPER_DIR}/src")

steps = [
    ("Công cụ hệ thống", lambda: sh("apt-get -qq install -y build-essential cmake ninja-build espeak-ng")),
    ("Mã nguồn Piper", lambda: sh(f"[ -d {PIPER_DIR} ] || git clone -q --depth 1 --branch v{PIPER_VERSION} https://github.com/OHF-voice/piper1-gpl.git {PIPER_DIR}")),
    ("Piper train (pip)", lambda: sh("python3 -m pip install -q -e '.[train]'", cwd=PIPER_DIR)),
    ("monotonic_align", lambda: sh("bash ./build_monotonic_align.sh", cwd=PIPER_DIR)),
    ("espeakbridge dựng sẵn", prebuilt_espeakbridge),
    ("Whisper, sherpa-onnx…", lambda: sh("python3 -m pip install -q soundfile librosa onnx sherpa-onnx transformers accelerate huggingface_hub" + (" demucs" if TACH_NHAC_NEN else ""))),
]
with tqdm(total=len(steps), desc="Cài đặt", unit="bước") as bar:
    for name, run in steps:
        bar.set_postfix_str(name)
        run()
        bar.update(1)

# Fail here, loudly, rather than hours later in step 6.
CHECK_ESPEAK = "from piper import espeakbridge; from piper.phonemize_espeak import EspeakPhonemizer; print('✓ espeak:', EspeakPhonemizer().phonemize('vi', 'Xin chào'))"
print(subprocess.run([sys.executable, '-c', CHECK_ESPEAK], capture_output=True, text=True, check=True).stdout.strip())
CHECK_ALIGN = "from piper.train.vits.monotonic_align import maximum_path; print('✓ monotonic_align')"
print(subprocess.run([sys.executable, '-c', CHECK_ALIGN], capture_output=True, text=True, check=True).stdout.strip())
sh("python3 -m piper.train fit --help")
print("✓ Piper train sẵn sàng")
""", title="3")

code(r"""
#@title 3b. Tách giọng khỏi nhạc nền (khi bật TACH_NHAC_NEN) { display-mode: "form" }
#@markdown Demucs `htdemucs_ft` (MIT) tách mỗi file trong `raw/` thành giọng nói và phần còn lại; chỉ giữ giọng.
#@markdown **Tách đến đâu lưu đến đó:** mỗi khúc 5 phút được lưu ngay lên Drive (`raw-vocals/.parts/`);
#@markdown bị ngắt hay lỗi thì chạy lại ô này, nó làm tiếp từ khúc dở. Xong cả file thì ghép thành `raw-vocals/<tên>.wav`.
#@markdown Thanh trên: số file; thanh dưới: các khúc của file đang tách.
import glob, shutil, subprocess, traceback
import numpy as np, soundfile as sf, torch
from tqdm.auto import tqdm
AUDIO_EXT = (".wav", ".mp3", ".m4a", ".flac", ".ogg", ".aac", ".mp4")
CHUNK_S, CONTEXT_S = 300, 2  # 5-minute pieces, 2 s of context each side so cuts do not click
LOCAL_INPUT = "/content/sep-input.wav"

def separate_file(model, path, target):
    sr = model.samplerate
    stem = os.path.basename(target)[:-4]
    parts_dir = f"{VOCALS_DIR}/.parts/{stem}"
    os.makedirs(parts_dir, exist_ok=True)
    # Decode once to stereo WAV on the local disk: chunks are then read directly, without decoding the whole file again.
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", path, "-ac", "2", "-ar", str(sr), LOCAL_INPUT], check=True)
    n = sf.info(LOCAL_INPUT).frames
    chunk, ctx = CHUNK_S * sr, CONTEXT_S * sr
    count = (n + chunk - 1) // chunk
    vocal_index = model.sources.index("vocals")
    done = sum(os.path.isfile(f"{parts_dir}/{k:04d}.wav") for k in range(count))
    with tqdm(total=count, initial=done, desc=stem[:40], unit="khúc", leave=False) as bar:
        for k in range(count):
            part = f"{parts_dir}/{k:04d}.wav"
            if os.path.isfile(part):
                continue
            begin = k * chunk
            a, b = max(0, begin - ctx), min(n, begin + chunk + ctx)
            x, _ = sf.read(LOCAL_INPUT, start=a, stop=b, dtype="float32", always_2d=True)
            x = x.T
            ref = x.mean(0)
            mean, std = float(ref.mean()), float(ref.std()) or 1.0
            with torch.no_grad():
                y = apply_model(model, torch.from_numpy((x - mean) / std)[None], device="cuda",
                                split=True, overlap=0.25, progress=False)[0, vocal_index]
            y = y.cpu().numpy() * std + mean
            y = y[:, begin - a: begin - a + min(chunk, n - begin)].mean(0)
            sf.write(part + ".tmp.wav", y, sr, subtype="PCM_16")
            os.replace(part + ".tmp.wav", part)
            bar.update(1)
            torch.cuda.empty_cache()
    # Every piece is on Drive: join them into the final file.
    with sf.SoundFile(target + ".tmp.wav", "w", sr, 1, subtype="PCM_16") as out:
        for k in range(count):
            out.write(sf.read(f"{parts_dir}/{k:04d}.wav", dtype="float32")[0])
    os.replace(target + ".tmp.wav", target)
    shutil.rmtree(parts_dir, ignore_errors=True)
    return n / sr

if not TACH_NHAC_NEN:
    print("Bỏ qua: TACH_NHAC_NEN đang tắt (ô 1).")
else:
    from demucs.pretrained import get_model
    from demucs.apply import apply_model
    files = sorted(f for f in glob.glob(f"{RAW_DIR}/**/*", recursive=True) if f.lower().endswith(AUDIO_EXT))
    if not files:
        raise SystemExit(f"Chưa có audio trong {RAW_DIR}")
    model = get_model("htdemucs_ft")
    model.eval()
    ok = failed = 0
    with tqdm(files, desc="Tách nhạc", unit="file") as bar:
        for path in bar:
            stem = os.path.splitext(os.path.basename(path))[0]
            target = f"{VOCALS_DIR}/{stem}.wav"
            if os.path.isfile(target):
                ok += 1
                continue
            bar.set_postfix_str(stem[:30])
            try:
                seconds = separate_file(model, path, target)
                ok += 1
                tqdm.write(f"✓ {stem} ({seconds / 60:.1f} phút)")
            except Exception:
                failed += 1
                tqdm.write(f"✗ {stem}: tách không được (các khúc đã xong vẫn được giữ, chạy lại ô này để làm tiếp)")
                traceback.print_exc()
            torch.cuda.empty_cache()
    print(f"Xong {ok} file, lỗi {failed}. Giọng đã tách nằm trong {VOCALS_DIR}: nghe thử vài file rồi chạy bước 4.")
    # Free the GPU for Whisper (step 4) and training (step 6).
    import gc
    del model
    gc.collect()
    torch.cuda.empty_cache()
""", title="3b")

md(r"""
## Bước 4 — Chuẩn bị dữ liệu

- Nếu `dataset/metadata.csv` **đã có**, ô này chỉ kiểm tra, không làm lại.
- Nếu chưa có: Whisper chép lời (lưu sau mỗi file, ngắt thì chạy lại để làm tiếp) các file trong `raw/` (hoặc `raw-vocals/` khi bật tách nhạc nền), cắt thành câu dài 1–15 giây, đổi sang 22 050 Hz mono.
- **Sau khi chạy xong, mở `SachNoi-voice/dataset/metadata.csv` trên Drive và sửa lời sai** (giữ định dạng `ten_file.wav|Lời đọc`), rồi chạy lại ô này để kiểm tra.

Số được đổi ra chữ ("1915" → "một nghìn chín trăm mười lăm") giống cách app đọc. Dòng có chữ viết tắt, ký hiệu lạ sẽ được liệt kê để bạn sửa tay.
""")

code(r"""
#@title 4. Cắt audio, chép lời, kiểm tra { display-mode: "form" }
import csv, glob, re, unicodedata
import numpy as np, soundfile as sf, librosa

DIGITS = ["không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"]

def read_triple(n, full):
    # Reads 0..999 the Vietnamese way ("mười lăm", "hai mươi mốt", "một trăm linh năm").
    h, t, u = n // 100, (n // 10) % 10, n % 10
    out = []
    if full or h:
        out += [DIGITS[h], "trăm"]
    if t == 0:
        if u and (full or h):
            out.append("linh")
    elif t == 1:
        out.append("mười")
    else:
        out += [DIGITS[t], "mươi"]
    if u:
        if u == 1 and t > 1:
            out.append("mốt")
        elif u == 5 and t > 0:
            out.append("lăm")
        elif u == 4 and t > 1:
            out.append("tư")
        else:
            out.append(DIGITS[u])
    return out

def read_number(n):
    if n == 0:
        return "không"
    units = ["", "nghìn", "triệu", "tỷ"]
    groups = []
    while n:
        groups.append(n % 1000)
        n //= 1000
    words = []
    for i in range(len(groups) - 1, -1, -1):
        g = groups[i]
        if g == 0:
            continue
        words += read_triple(g, full=i < len(groups) - 1)
        if units[i % 4]:
            words.append(units[i % 4])
    return " ".join(words)

def normalize_text(text):
    text = unicodedata.normalize("NFC", text).strip()
    text = re.sub(r"(\d+)[.,](\d{3})\b", r"\1\2", text)  # 1.000 → 1000
    text = re.sub(r"\d+", lambda m: read_number(int(m.group())), text)
    return re.sub(r"\s+", " ", text)

VIET_OK = re.compile(r"^[\w\s.,!?;:…\-–—'\"“”‘’()]+$")
AUDIO_EXT = (".wav", ".mp3", ".m4a", ".flac", ".ogg", ".aac", ".mp4")

if not os.path.isfile(CSV_PATH):
    files = sorted(
        f for f in glob.glob(f"{SOURCE_DIR}/**/*", recursive=True)
        if f.lower().endswith(AUDIO_EXT) and "/." not in f and not f.endswith(".tmp.wav")
    )
    if not files:
        raise SystemExit(f"Chưa có audio trong {SOURCE_DIR}" + (" (chạy bước 3b trước)" if TACH_NHAC_NEN else ""))
    # Whisper on PyTorch (Transformers): matches Colab's CUDA, unlike faster-whisper's CTranslate2 build.
    import gc, torch
    # Models left on the GPU by earlier cells (Demucs) or failed runs would leave Whisper no room.
    for leftover in ("model", "whisper", "asr", "tts"):
        globals().pop(leftover, None)
    gc.collect()
    torch.cuda.empty_cache()
    free, total = torch.cuda.mem_get_info()
    print(f"GPU trống {free / 2**30:.1f}/{total / 2**30:.1f} GB")
    if free < 6 * 2**30:
        print("⚠ GPU còn ít bộ nhớ: nếu lỗi hết bộ nhớ, chọn Runtime → Restart session rồi chạy ô 1, 2, 4.")
    from transformers import pipeline
    asr = pipeline(
        "automatic-speech-recognition",
        model=f"openai/whisper-{WHISPER_MODEL}",
        torch_dtype=torch.float16,
        device="cuda:0",
    )
    # Saved file by file: a disconnect only loses the file being transcribed.
    partial = CSV_PATH + ".partial"
    done_list = f"{DATASET_DIR}/.done-files.txt"
    done = set(open(done_list, encoding="utf-8").read().splitlines()) if os.path.isfile(done_list) else set()
    idx = sum(1 for _ in open(partial, encoding="utf-8")) if os.path.isfile(partial) else 0
    kept = dropped = 0.0
    from tqdm.auto import tqdm
    file_bar = tqdm(files, desc="Chép lời", unit="file", initial=0)
    for path in file_bar:
        base = os.path.basename(path)
        if base in done:
            continue
        file_bar.set_postfix_str(base[:30])
        audio, _ = librosa.load(path, sr=SAMPLE_RATE, mono=True)
        audio16 = librosa.resample(audio, orig_sr=SAMPLE_RATE, target_sr=16000).astype(np.float32)
        # Whisper's own long-form transcription (sequential 30 s windows that follow its timestamps):
        # more accurate words and cut points than the pipeline's parallel chunks, and lighter on the GPU.
        try:
            result = asr(
                {"raw": audio16, "sampling_rate": 16000},
                return_timestamps=True,
                generate_kwargs={"language": "vi", "task": "transcribe"},
            )
        except torch.cuda.OutOfMemoryError:
            gc.collect()
            torch.cuda.empty_cache()
            tqdm.write("  hết bộ nhớ GPU: chuyển sang cắt khúc 30 giây, từng khúc một")
            result = asr(
                {"raw": audio16, "sampling_rate": 16000},
                chunk_length_s=30,
                batch_size=1,
                return_timestamps=True,
                generate_kwargs={"language": "vi", "task": "transcribe"},
            )
        rows = []
        for chunk in result["chunks"]:
            start, end = chunk["timestamp"]
            text = chunk["text"].strip()
            if start is None:
                continue
            if end is None:
                end = len(audio) / SAMPLE_RATE
            dur = end - start
            # Keep 1–15 s sentences; drop hallucinated or garbled text (far too many/few letters per second).
            rate = len(text) / dur if dur > 0 else 0
            if dur < 1.0 or dur > 15.0 or not text or rate > 25 or rate < 3:
                dropped += max(dur, 0)
                continue
            a = audio[int(max(0, start - 0.05) * SAMPLE_RATE): int((end + 0.15) * SAMPLE_RATE)]
            peak = float(np.max(np.abs(a))) or 1.0
            a = a / peak * 0.95
            name = f"{idx:05d}.wav"
            sf.write(f"{WAVS_DIR}/{name}", a, SAMPLE_RATE, subtype="PCM_16")
            rows.append((name, normalize_text(text)))
            kept += dur
            idx += 1
        with open(partial, "a", encoding="utf-8", newline="") as f:
            for name, text in rows:
                f.write(f"{name}|{text}\n")
        with open(done_list, "a", encoding="utf-8") as f:
            f.write(base + "\n")
        tqdm.write(f"✓ {base}: {len(rows)} câu (tổng {idx})")
    os.replace(partial, CSV_PATH)
    if os.path.isfile(done_list):
        os.remove(done_list)
    print(f"Phiên này giữ {kept / 60:.1f} phút, bỏ {dropped / 60:.1f} phút (quá ngắn/dài hoặc lời không khớp).")

# Check (also for hand-made datasets).
from tqdm.auto import tqdm
rows, problems, seconds = [], [], 0.0
with open(CSV_PATH, encoding="utf-8") as f:
    lines = f.readlines()
for line_no, line in enumerate(tqdm(lines, desc="Kiểm tra dữ liệu", unit="câu"), 1):
    if True:
        line = line.rstrip("\n")
        if not line:
            continue
        if "|" not in line:
            problems.append((line_no, "thiếu dấu |", line))
            continue
        name, text = line.split("|", 1)
        wav = f"{WAVS_DIR}/{name}"
        if not os.path.isfile(wav):
            problems.append((line_no, "không thấy file audio", name))
            continue
        seconds += sf.info(wav).duration
        fixed = normalize_text(text)
        if not VIET_OK.match(fixed):
            problems.append((line_no, "ký tự lạ", fixed))
        elif re.search(r"\b[A-ZĐ]{2,}\b", fixed):
            problems.append((line_no, "có chữ viết tắt (hãy viết ra cách đọc)", fixed))
        rows.append((name, fixed))
with open(CSV_PATH, "w", encoding="utf-8", newline="") as f:
    for name, text in rows:
        f.write(f"{name}|{text}\n")
print(f"{len(rows)} câu, {seconds / 60:.1f} phút audio.")
if seconds < 30 * 60:
    print("⚠ Ít hơn 30 phút: giọng sẽ kém ổn định. Nên thu thêm.")
for p in problems[:50]:
    print(f"  dòng {p[0]}: {p[1]} → {p[2][:90]}")
if problems:
    print(f"⚠ {len(problems)} dòng cần xem lại trong {CSV_PATH} (sửa rồi chạy lại ô này).")
else:
    print("✓ Dữ liệu ổn")
""", title="4")

code(r"""
#@title 5. Tải checkpoint giọng xuất phát (lưu trên Drive, chỉ tải một lần) { display-mode: "form" }
#@markdown Giọng chọn ở ô 1. Repo `quangdung/Piper_checkpoint` cần token Hugging Face (Secrets → `HF_TOKEN`)
#@markdown và đã bấm *Agree and access repository* trên trang repo. Kiểm tra bộ âm vị ngay sau khi tải, trước khi tốn giờ train.
import json, shutil, urllib.request
from tqdm.auto import tqdm
VAIS_URL = "https://huggingface.co/datasets/rhasspy/piper-checkpoints/resolve/main/vi/vi_VN/vais1000/medium"

def download(url, target, label):
    if os.path.isfile(target):
        return
    part = target + ".part"
    with urllib.request.urlopen(url) as r, open(part, "wb") as out:
        total = int(r.headers.get("Content-Length") or 0) or None
        with tqdm(total=total, desc=label, unit="B", unit_scale=True, unit_divisor=1024) as bar:
            while True:
                block = r.read(1 << 20)
                if not block:
                    break
                out.write(block)
                bar.update(len(block))
    os.replace(part, target)

def hf_token():
    try:
        from google.colab import userdata
        token = userdata.get("HF_TOKEN")
        if token:
            return token
    except Exception:
        pass
    from getpass import getpass
    return getpass("Token Hugging Face (Read), hoặc thêm HF_TOKEN vào Secrets để khỏi nhập lại: ").strip()

def hf_download(filename, target):
    if os.path.isfile(target):
        return
    from huggingface_hub import hf_hub_download
    from huggingface_hub.utils import GatedRepoError, HfHubHTTPError
    try:
        local = hf_hub_download(BASE_REPO, filename, token=TOKEN, cache_dir="/content/hf-cache")
    except GatedRepoError:
        raise SystemExit(
            f"✗ Chưa có quyền tải {BASE_REPO}: đăng nhập Hugging Face, mở https://huggingface.co/{BASE_REPO} "
            "và bấm 'Agree and access repository', rồi chạy lại ô này (token phải của đúng tài khoản đó)."
        )
    except HfHubHTTPError as e:
        raise SystemExit(f"✗ Tải {filename} không được: {e}")
    shutil.copy(local, target + ".part")  # local disk → Drive, then rename: no half file on Drive
    os.replace(target + ".part", target)

if BASE_FILE is None:
    download(f"{VAIS_URL}/epoch%3D1499-step%3D90000.ckpt", BASE_CKPT, "Checkpoint VAIS-1000")
    download(f"{VAIS_URL}/config.json", BASE_CONFIG, "Cấu hình")
else:
    TOKEN = hf_token()
    if not TOKEN:
        raise SystemExit("✗ Cần token Hugging Face để tải giọng này (hoặc chọn 'VAIS-1000 (không cần token)' ở ô 1).")
    with tqdm(total=2, desc=f"Tải {GIONG_GOC}", unit="file") as bar:
        hf_download("config.json", BASE_CONFIG)
        bar.update(1)
        hf_download(BASE_FILE, BASE_CKPT)
        bar.update(1)

# The app reads only voices whose phonemes carry the tone digits (espeak "vi"): check before training.
base_config = json.load(open(BASE_CONFIG, encoding="utf-8"))
id_map = base_config.get("phoneme_id_map", {})
missing = [d for d in "2456" if d not in id_map]
voice = (base_config.get("espeak") or {}).get("voice")
rate = (base_config.get("audio") or {}).get("sample_rate")
if missing or voice != "vi" or rate != SAMPLE_RATE:
    raise SystemExit(
        f"✗ Giọng xuất phát không hợp với app (espeak {voice!r}, {rate} Hz, thiếu thanh điệu {missing}). "
        "Chọn giọng khác ở ô 1."
    )
print(f"✓ {GIONG_GOC}: {BASE_CKPT} ({os.path.getsize(BASE_CKPT) / 1e6:.0f} MB), espeak 'vi', {rate} Hz, có số thanh điệu")
""", title="5")

code(r"""
#@title 6. Train (chạy lại ô này sau khi Colab ngắt: tự train tiếp) { display-mode: "form" }
#@markdown Thanh trên: số epoch (kèm giây/epoch và thời gian còn lại); thanh dưới: các bước của epoch đang chạy.
#@markdown **Nghe thử giữa chừng:** từ khoảng epoch 50, bấm ■ (dừng) → chạy ô 7 và 8 → chạy lại ô này để train tiếp
#@markdown (chỉ mất phần dở của epoch đang chạy). Giọng ổn thì dừng hẳn, không cần chờ hết MAX_EPOCHS.
import glob, math, re, subprocess, sys, time
from tqdm.auto import tqdm
lasts = sorted(glob.glob(f"{RUN_DIR}/lightning_logs/version_*/checkpoints/last.ckpt"), key=os.path.getmtime)
cmd = [
    sys.executable, "-m", "piper.train", "fit",
    "--data.voice_name", VOICE_NAME,
    "--data.csv_path", CSV_PATH,
    "--data.audio_dir", WAVS_DIR,
    "--model.sample_rate", str(SAMPLE_RATE),
    "--data.espeak_voice", "vi",
    "--data.cache_dir", CACHE_DIR,
    "--data.config_path", CONFIG_PATH,
    "--data.batch_size", str(BATCH_SIZE),
    "--trainer.max_epochs", str(MAX_EPOCHS),
    "--trainer.default_root_dir", RUN_DIR,
]
if lasts:
    # Resume this voice: epoch counter, optimizer and weights from the last session.
    cmd += ["--ckpt_path", lasts[-1]]
    print("Train tiếp từ", lasts[-1])
else:
    # First session: start from the chosen voice's weights (same phoneme set as the app), epochs from 0.
    if not os.path.isfile(BASE_CKPT):
        raise SystemExit("✗ Chưa có checkpoint giọng xuất phát: chạy ô 5 trước.")
    cmd += ["--model.warmstart_ckpt", BASE_CKPT]
    print("Bắt đầu từ giọng", GIONG_GOC)
utterances = sum(1 for line in open(CSV_PATH, encoding="utf-8") if line.strip())
steps_per_epoch = math.ceil(utterances / BATCH_SIZE)
print(f"{utterances} câu, batch {BATCH_SIZE} → {steps_per_epoch} bước mỗi epoch, tối đa {MAX_EPOCHS} epoch")
print("(Lần đầu mỗi phiên, Piper chuẩn bị âm vị và audio trước khi vào epoch đầu: có thể mất vài phút.)")

EPOCH = re.compile(r"Epoch (\d+):")
STEP = re.compile(r"\|\s*(\d+)/(\d+)\s*\[")
epoch_bar = tqdm(total=MAX_EPOCHS, desc="Epoch", unit="epoch")
step_bar = tqdm(total=steps_per_epoch, desc="Epoch đang chạy", unit="bước")
proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, cwd="/content", bufsize=0)
buffer, current, epoch_started, durations = b"", None, time.time(), []
try:
    while True:
        chunk = os.read(proc.stdout.fileno(), 65536)
        if not chunk:
            break
        # Progress bars redraw with \r: split on both \r and \n and look at each redraw.
        pieces = re.split(rb"[\r\n]", buffer + chunk)
        buffer = pieces.pop()
        for piece in pieces:
            text = piece.decode("utf-8", "replace").strip()
            if not text:
                continue
            m = EPOCH.search(text)
            if m:
                epoch = int(m.group(1))
                if epoch != current:
                    if current is not None:
                        durations.append(time.time() - epoch_started)
                        recent = durations[-10:]
                        per_epoch = sum(recent) / len(recent)
                        left = (MAX_EPOCHS - epoch) * per_epoch / 3600
                        epoch_bar.set_postfix_str(f"{per_epoch:.0f} s/epoch · còn ~{left:.1f} giờ")
                    epoch_bar.n = epoch
                    epoch_bar.refresh()
                    step_bar.reset(total=steps_per_epoch)
                    step_bar.set_description(f"Epoch {epoch}")
                    current, epoch_started = epoch, time.time()
                s = STEP.search(text)
                if s:
                    done, total = int(s.group(1)), int(s.group(2))
                    if step_bar.total != total:
                        step_bar.total = total
                    step_bar.n = done
                    step_bar.refresh()
                continue
            if "Validation" in text or "it/s" in text or "s/it" in text:
                continue
            tqdm.write(text[:400])
except KeyboardInterrupt:
    # Stop the training process too, not only this cell.
    proc.terminate()
    try:
        proc.wait(timeout=60)
    except subprocess.TimeoutExpired:
        proc.kill()
    step_bar.close()
    epoch_bar.close()
    print("■ Đã dừng. Checkpoint của epoch xong gần nhất (last.ckpt) đã lưu trên Drive:")
    print("  chạy ô 7 và 8 để nghe thử; chạy lại ô 6 để train tiếp.")
else:
    code = proc.wait()
    if code == 0 and current is not None:
        epoch_bar.n = current + 1  # the last epoch finished
        epoch_bar.refresh()
    step_bar.close()
    epoch_bar.close()
    print("✓ Train xong" if code == 0 else f"✗ Train dừng với mã {code} (xem lỗi phía trên)")
""", title="6")

code(r"""
#@title 7. Xuất giọng cho Sách Nói (.zip) { display-mode: "form" }
#@markdown Dùng checkpoint mới nhất. Có thể chạy giữa chừng để nghe thử rồi train tiếp.
import json, shutil, subprocess, zipfile, onnx
from tqdm.auto import tqdm

ckpts = sorted(glob.glob(f"{RUN_DIR}/lightning_logs/version_*/checkpoints/last.ckpt"), key=os.path.getmtime)
if not ckpts:
    raise SystemExit("Chưa có checkpoint: chạy bước 6 trước.")
ckpt = ckpts[-1]
out_dir = f"/content/export/vi_VN-{VOICE_NAME}-medium"
shutil.rmtree(out_dir, ignore_errors=True)
os.makedirs(out_dir)
onnx_path = f"{out_dir}/vi_VN-{VOICE_NAME}-medium.onnx"
config = json.load(open(CONFIG_PATH, encoding="utf-8"))
id_map = config["phoneme_id_map"]
zip_path = f"{EXPORT_DIR}/{VOICE_NAME}.zip"

def export_onnx():
    r = subprocess.run([sys.executable, "-m", "piper.train.export_onnx", "--checkpoint", ckpt, "--output-file", onnx_path],
                       capture_output=True, text=True, cwd="/content")
    if r.returncode != 0:
        print(r.stdout[-3000:], r.stderr[-3000:])
        raise SystemExit("✗ Xuất ONNX không được")

def write_tokens():
    # tokens.txt exactly like sherpa-onnx's piper script: "<symbol> <id>" per line, Unix line ends.
    # One character per symbol: sherpa-onnx refuses "aɪ", "oʊ"… (English diphthongs newer Piper configs
    # list) and the app would exit on them; its phonemizer never writes them.
    with open(f"{out_dir}/tokens.txt", "w", encoding="utf-8", newline="\n") as f:
        for symbol, ids in id_map.items():
            if len(symbol) == 1:
                f.write(f"{symbol} {ids[0]}\n")

def add_metadata():
    # Metadata sherpa-onnx reads from Piper models.
    model = onnx.load(onnx_path)
    meta = {
        "model_type": "vits",
        "comment": "piper",
        "language": (config.get("language") or {}).get("name_english", "Vietnamese"),
        "voice": (config.get("espeak") or {}).get("voice", "vi"),
        "has_espeak": 1,
        "n_speakers": config.get("num_speakers", 1),
        "sample_rate": (config.get("audio") or {}).get("sample_rate", SAMPLE_RATE),
    }
    for k, v in meta.items():
        p = model.metadata_props.add()
        p.key, p.value = k, str(v)
    onnx.save(model, onnx_path)

def check_phonemes():
    # Same check the app makes: tone digits must be phoneme symbols, and ids should match the starting voice.
    missing = [d for d in "2456" if d not in id_map]
    if missing:
        raise SystemExit(f"✗ Bộ âm vị thiếu thanh điệu {missing}: app sẽ không nhận giọng này.")
    base_map = json.load(open(BASE_CONFIG, encoding="utf-8"))["phoneme_id_map"]
    differ = [s for s in base_map if id_map.get(s) != base_map[s]]
    if differ:
        tqdm.write(f"⚠ {len(differ)} ký hiệu âm vị có id khác giọng xuất phát (ví dụ {differ[:5]}). App vẫn dùng tokens.txt của giọng này.")

def make_zip():
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
        z.write(onnx_path, os.path.basename(onnx_path))
        z.write(f"{out_dir}/tokens.txt", "tokens.txt")

steps = [("Xuất ONNX", export_onnx), ("tokens.txt", write_tokens), ("Metadata sherpa-onnx", add_metadata),
         ("Kiểm tra âm vị", check_phonemes), ("Đóng gói .zip", make_zip)]
with tqdm(total=len(steps), desc="Xuất giọng", unit="bước") as bar:
    for name, run in steps:
        bar.set_postfix_str(name)
        run()
        bar.update(1)
print(f"✓ {zip_path} ({os.path.getsize(zip_path) / 1e6:.0f} MB), từ {os.path.basename(os.path.dirname(os.path.dirname(ckpt)))}/{os.path.basename(ckpt)}")
print("Tải file này về điện thoại → Sách Nói → Giọng đọc → Thêm giọng từ file (.zip).")
""", title="7")

code(r"""
#@title 8. Nghe thử trong Colab (tuỳ chọn) { display-mode: "form" }
TEXT = "Xin chào. Đây là giọng đọc của tôi, được train cho ứng dụng Sách Nói."  #@param {type:"string"}
import sherpa_onnx, soundfile as sf
from IPython.display import Audio
if not os.path.isdir("/content/espeak-ng-data"):
    !wget -q https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/espeak-ng-data.tar.bz2 -O /content/espeak.tar.bz2 && tar xf /content/espeak.tar.bz2 -C /content
tts = sherpa_onnx.OfflineTts(
    sherpa_onnx.OfflineTtsConfig(
        model=sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(
                model=onnx_path, tokens=f"{out_dir}/tokens.txt", data_dir="/content/espeak-ng-data"
            ),
            num_threads=2,
        )
    )
)
audio = tts.generate(TEXT, sid=0, speed=1.0)
sf.write("/content/test.wav", audio.samples, audio.sample_rate)
Audio("/content/test.wav")
""", title="8")

notebook = {
    "nbformat": 4,
    "nbformat_minor": 0,
    "metadata": {
        "colab": {"provenance": [], "gpuType": "T4", "toc_visible": True},
        "kernelspec": {"name": "python3", "display_name": "Python 3"},
        "language_info": {"name": "python"},
        "accelerator": "GPU",
    },
    "cells": cells,
}
out = Path(__file__).with_name("SachNoi_voice_training.ipynb")
out.write_text(json.dumps(notebook, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
print("wrote", out)
