# Train giọng đọc cá nhân trên Google Colab

Notebook [`SachNoi_voice_training.ipynb`](SachNoi_voice_training.ipynb) train tiếp (fine-tune) một giọng Piper tiếng Việt có sẵn bằng audio của bạn, rồi xuất file `.zip` để nhập vào app: **Giọng đọc → Thêm giọng từ file (.zip)**.

Giọng xuất phát mặc định lấy từ [`quangdung/Piper_checkpoint`](https://huggingface.co/quangdung/Piper_checkpoint) (VITS medium, 22 050 Hz, train tiếp từ VAIS-1000 tới epoch ~4 800; giọng nam Gia Hiếu, Quốc Khánh và các giọng khác). Chọn giọng **gần giọng bạn nhất** ở ô 1 (nghe mẫu trên trang repo): xuất phát từ giọng đã nói tiếng Việt tốt nên thường chỉ cần 50–200 epoch thay vì 200–500 epoch từ VAIS-1000. Vẫn chọn được VAIS-1000 gốc.

> Chỉ dùng giọng của chính bạn, hoặc của người đã đồng ý bằng văn bản.

## Mở notebook

Mở thẳng từ GitHub để luôn chạy bản mới nhất (repo riêng tư, cần cho Colab quyền đọc một lần):

**[Mở trong Colab](https://colab.research.google.com/github/longquoc47krb/sachnoi/blob/main/tools/voice-training/SachNoi_voice_training.ipynb)**

Lần đầu: Colab → **File → Open notebook → tab GitHub** → tích **Include private repos** → cho phép Colab đọc repo → chọn `longquoc47krb/sachnoi` → `tools/voice-training/SachNoi_voice_training.ipynb`. Những lần sau chỉ cần bấm link trên.

- **Runtime → Change runtime type → T4 GPU**.
- Sửa giá trị ở ô 1 (tên giọng, `TACH_NHAC_NEN`…) **mỗi lần mở**: notebook mở từ GitHub không lưu thay đổi (trừ khi *File → Save a copy in Drive*, nhưng bản copy sẽ không tự cập nhật nữa). Dữ liệu, checkpoint, giọng đã tách đều nằm trên Drive nên không mất.
- Khi notebook được sửa trên GitHub: đóng tab Colab và bấm lại link để lấy bản mới.

## Token Hugging Face (cho giọng của quangdung)

Repo `quangdung/Piper_checkpoint` yêu cầu đăng nhập:

1. Đăng nhập huggingface.co, mở <https://huggingface.co/quangdung/Piper_checkpoint>, bấm **Agree and access repository**.
2. **Settings → Access Tokens → Create new token**, loại **Read**.
3. Trong Colab: biểu tượng 🔑 **Secrets** bên trái → thêm `HF_TOKEN` = token, bật **Notebook access**. (Không thêm thì ô 5 hỏi token mỗi lần chạy.)

Chọn `VAIS-1000 (không cần token)` ở ô 1 thì bỏ qua phần này. Repo ghi giấy phép MIT; đọc trang repo trước khi dùng giọng train ra ngoài mục đích cá nhân.

## Chuẩn bị audio

- Một người đọc, phòng yên tĩnh, không nhạc nền, micro cố định. Tối thiểu 30–60 phút, tốt hơn 2–3 giờ.
- Chép file (wav/mp3/m4a/flac) vào Google Drive: `MyDrive/SachNoi-voice/raw/`.
- Đã có đoạn cắt sẵn kèm lời? Chép vào `MyDrive/SachNoi-voice/dataset/wavs/` và tạo `dataset/metadata.csv`, mỗi dòng `ten_file.wav|Lời đọc` (không có dòng tiêu đề).

## Audio có nhạc nền

Bật **TACH_NHAC_NEN** ở ô 1 rồi chạy ô 3b: Demucs (`htdemucs_ft`, giấy phép MIT) tách giọng nói khỏi nhạc và tiếng ồn, lưu vào `MyDrive/SachNoi-voice/raw-vocals/`; ô 4 dùng thư mục này thay cho `raw/`. Tách đến đâu lưu đến đó: mỗi khúc 5 phút được lưu ngay lên Drive, bị ngắt thì chạy lại ô 3b để làm tiếp.

Giọng tách ra thường còn chút dư âm nhạc và hơi méo ở đoạn nhạc to, nên giọng train ra kém hơn khi dùng bản thu sạch. Nghe thử vài file trong `raw-vocals/`; đoạn nào còn nhạc rõ thì xoá dòng tương ứng trong `metadata.csv` sau bước 4.

## Các bước trong notebook

| Ô | Việc | Thời gian |
|---|---|---|
| 1 | Cấu hình: tên giọng, **giọng xuất phát**, số epoch, batch size | — |
| 2 | Kiểm tra GPU, kết nối Drive | 1 phút |
| 3 | Cài Piper train (piper1-gpl), Whisper (Transformers), sherpa-onnx | 5–10 phút/phiên |
| 3b | *(tuỳ chọn)* Tách giọng khỏi nhạc nền bằng Demucs → `raw-vocals/` | ~1/10 thời lượng audio |
| 4 | Whisper chép lời, cắt câu 1–15 giây, đổi số ra chữ, kiểm tra lời | ~1/5 thời lượng audio |
| 5 | Tải checkpoint giọng xuất phát (846 MB, lưu trên Drive), kiểm tra bộ âm vị có số thanh điệu | 1 lần mỗi giọng |
| 6 | Train | nhiều giờ |
| 7 | Xuất `.onnx` + `tokens.txt` → `SachNoi-voice/export/<tên>.zip` | 1–2 phút |
| 8 | Nghe thử ngay trong Colab | — |

**Sau ô 4:** mở `SachNoi-voice/dataset/metadata.csv` trên Drive, sửa chỗ Whisper nghe sai, rồi chạy lại ô 4 để kiểm tra. Lời đúng quan trọng hơn số giờ audio.

**Colab ngắt giữa chừng** (bản miễn phí thường vài giờ): mở lại notebook, chạy ô 1, 2, 3 rồi ô 6. (Đổi giọng xuất phát giữa chừng không có tác dụng: đã có checkpoint thì luôn train tiếp từ đó. Muốn đổi, xoá thư mục `training/` trên Drive.) Checkpoint nằm trên Drive (`SachNoi-voice/training/`) nên train tự tiếp tục từ `last.ckpt`.

**Train mất bao lâu:** mỗi epoch là một lượt qua toàn bộ dữ liệu; với ~1 giờ audio trên T4 khoảng 0,5–1 phút. Ô 6 in thời gian mỗi epoch và ước tính thời gian còn lại. Xuất phát từ giọng của quangdung, giọng thường nghe được sau 50–200 epoch (từ VAIS-1000: 200–500), không cần chạy hết `MAX_EPOCHS`.

**Khi nào dừng:** từ khoảng epoch 50, bấm ■ ở ô 6 (tiến trình train dừng hẳn, checkpoint của epoch xong gần nhất đã lưu trên Drive), chạy ô 7 và 8 để nghe thử. Giọng ổn thì xong; chưa ổn thì chạy lại ô 6 để train tiếp (tăng `MAX_EPOCHS` nếu đã chạy hết).

## Vì sao làm như vậy

- **Train tiếp từ giọng có sẵn (các giọng của quangdung cũng gốc VAIS-1000), âm vị espeak `vi`:** app tự chuyển chữ thành âm vị theo đúng bộ ký hiệu đó (có số thanh điệu 2, 4, 5, 6), nên giọng mới đọc đúng thanh điệu, và cần ít dữ liệu hơn nhiều so với train từ đầu. Ô 7 kiểm tra điều này giống như app.
- **Đổi số ra chữ khi chuẩn bị lời:** app đọc "1915" thành "một nghìn chín trăm mười lăm"; lời train cũng phải viết như vậy.
- **File xuất:** `.onnx` có metadata mà sherpa-onnx cần (`model_type=vits`, `comment=piper`, `sample_rate`…) và `tokens.txt` sinh từ `phoneme_id_map`, theo đúng script của sherpa-onnx.
- Công cụ train (piper1-gpl) theo giấy phép GPL, chỉ chạy trên Colab, không đóng gói vào app. Model bạn train ra thuộc về bạn.

## Sửa notebook

Notebook được sinh từ [`make_notebook.py`](make_notebook.py). Sửa file này rồi chạy lại:

```bash
python tools/voice-training/make_notebook.py
```

## Dùng giọng Piper có sẵn trên mạng

App chỉ đọc đúng thanh điệu với giọng dùng âm vị espeak `vi` **có số thanh điệu** (2, 4, 5, 6 trong `tokens.txt`/`phoneme_id_map`), như `vi_VN-vais1000-medium`. Nơi tìm:

- Giọng chính thức: <https://huggingface.co/rhasspy/piper-voices/tree/main/vi/vi_VN> (nghe thử: <https://rhasspy.github.io/piper-samples/>). Trong 3 giọng tiếng Việt, chỉ **vais1000** dùng được; `vivos` và `25hours_single` thiếu số thanh điệu.
- Cộng đồng trên Hugging Face: tìm "piper vietnamese" / "piper vi_VN". **Đọc MODEL_CARD/README để biết giấy phép và nguồn dữ liệu train** trước khi dùng, nhất là khi phát hành app.

Chuyển sang file nhập được vào app:

```bash
pip install onnx
python tools/voice-training/piper_to_sachnoi.py duong/dan/vi_VN-ten-giong-medium.onnx
```

Script đọc `.onnx.json` đi kèm, thêm metadata sherpa-onnx, tạo `tokens.txt`, kiểm tra số thanh điệu và tạo `.zip` cạnh model. Giọng đã chuyển sẵn cho sherpa-onnx (thư mục `vits-piper-…` có `tokens.txt`) cũng dùng được lệnh này.
