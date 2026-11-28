# Phase 0 · Tuần 3 — Benchmark giọng offline

- **Ngày đo:** 2026-11-28
- **Máy:** OPPO Find X8 (PKB110), 8 nhân, Android 17. Đang sạc, pin 98–100%, thermal 1–2.
- **Engine:** sherpa-onnx 1.13.8 (CPU), model `vits-piper-vi_VN-*` từ release `tts-models` của sherpa-onnx.
- **Đoạn mẫu:** [`testdata/tts-sample-vi.txt`](../../testdata/tts-sample-vi.txt), 33 câu, 2.501 ký tự, khoảng 2,5–3,5 phút audio.
- **Cách đo:** [`PiperBenchmarkTest`](../../app/src/androidTest/kotlin/app/sachnoi/poc/PiperBenchmarkTest.kt), chạy mỗi giọng/số luồng một lần, **app ở foreground**.

```bash
adb shell am instrument -w -e class app.sachnoi.poc.PiperBenchmarkTest \
  -e voice vits-piper-vi_VN-vais1000-medium -e threads 2 \
  app.sachnoi.test/androidx.test.runner.AndroidJUnitRunner
```

> ⚠️ **Không đo khi app chạy nền.** ColorOS bóp CPU ("Hans") và kill ("nirvana") process chạy nền. Cùng một model, cùng 1 luồng, RTF tăng từ 0,29 lên 1,28, có câu treo hàng chục giây.

## Kết quả

Chú thích các cột:
- **Nạp:** thời gian load model.
- **RAM:** RSS tăng thêm sau khi nạp model và đọc hết đoạn mẫu.
- **Câu ngắn:** "Chương XIV." (11 ký tự).
- **Câu 72 ký tự:** thời gian từ lúc gửi câu tới lúc có audio, với một câu dài điển hình.
- **RTF:** tổng thời gian tổng hợp chia tổng thời lượng audio. **p95:** RTF của câu chậm thứ 95%.

| Giọng | Kích thước .onnx | Luồng | Nạp | RAM | Câu ngắn | Câu 72 ký tự | RTF | p95 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **vais1000-medium** (fp32) | 63 MB | 1 | 0,74 s | 322 MB | 112 ms | 1.023 ms | 0,290 | 0,351 |
| **vais1000-medium** (fp32) | 63 MB | **2** | 0,77 s | 317 MB | 133 ms | **822 ms** | **0,118** | 0,126 |
| **vais1000-medium** (fp32) | 63 MB | 4 | 0,74 s | 325 MB | 65 ms | 539 ms | 0,074 | 0,083 |
| vais1000-medium-int8 | 19 MB | 1 | 2,16 s | 245 MB | 254 ms | 1.761 ms | 0,356 | 0,393 |
| vais1000-medium-int8 | 19 MB | 2 | 1,45 s | 244 MB | 158 ms | 2.043 ms | 0,303 | 0,311 |
| vais1000-medium-int8 | 19 MB | 4 | 1,43 s | 231 MB | 145 ms | 1.907 ms | 0,274 | 0,285 |
| 25hours_single-low (fp32) | 63 MB | 2 | 1,15 s | 345 MB | 105 ms | 786 ms | 0,096 | 0,102 |
| 25hours_single-low-int8 | 19 MB | 2 | 1,58 s | 283 MB | 161 ms | 1.729 ms | 0,222 | 0,240 |
| vivos-x_low (fp32) | 32 MB | 2 | 0,78 s | 357 MB | 166 ms | 681 ms | 0,075 | 0,078 |
| vivos-x_low-int8 | 14 MB | 2 | 1,50 s | 292 MB | 263 ms | 1.928 ms | 0,246 | 0,266 |
| *Google TTS `vi-vn-x-vid-local` (tuần 2)* | — | — | — | — | 72 ms | ~250 ms | 0,03–0,05 | thỉnh thoảng treo > 60 s |

## Nhận xét
1. **Mọi giọng Piper fp32 đều đạt RTF < 0,3 trên máy mạnh từ 2 luồng trở lên.** Riêng `vais1000-medium` 1 luồng sát ngưỡng (p95 0,35).
2. **int8 chậm hơn fp32 2,5–3 lần** trên CPU này. Bản int8 lượng tử hoá động nên mỗi lần chạy phải dequantize, và đường chạy fp32 của onnxruntime trên ARMv9 đã rất tối ưu. int8 chỉ tiết kiệm dung lượng file (3,3 lần) và khoảng 70 MB RAM. → **Không mặc định dùng int8.** Cần đo lại trên máy tầm trung (A7x/A5x đời cũ) trước khi kết luận cho mọi máy.
3. **RAM vượt mục tiêu 250 MB** (khoảng 320 MB với vais1000 fp32). Phần lớn là bộ nhớ arena của onnxruntime. Phase 2 cần thử tắt arena hoặc giới hạn bộ nhớ, và đo PSS thay vì RSS.
4. **Độ trễ câu đầu:** câu 72 ký tự mất 0,8 s với 2 luồng, đạt mục tiêu < 1 s nhưng sát. Phase 2 nên tổng hợp trước câu đầu ngay lúc mở sách, và chia câu dài hơn ~120 ký tự thành 2 phần cho câu đầu.
5. Nghe thử: file WAV của từng giọng (cùng đoạn mẫu) được kéo về `build/poc-reports/piper-wav/`, không commit. Có thể tạo lại bằng lệnh ở trên.

## Chưa làm
- [ ] Đo trên máy **tầm trung** và máy **yếu**. Chỉ có 1 máy nên mới đo được máy mạnh.
- [ ] 5 người nghe chấm điểm 1–5 (WAV đã sẵn sàng).
- [ ] Đo pin khi tắt màn hình 1 giờ (mục tiêu < 8%/giờ).
