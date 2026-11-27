# Roadmap — App Android Sách Nói (TTS cho EPUB, MOBI, PDF, …)

> Mục tiêu: người dùng nhập file sách (EPUB, MOBI/AZW3, PDF, TXT, DOCX, FB2…) và nghe bằng giọng đọc tự nhiên, ưu tiên **tiếng Việt**, chạy **hoàn toàn offline**.
>
> **Offline-only:** không có backend, không gọi API TTS bên ngoài. Mọi bước xử lý đều chạy trên máy, nên sách của người dùng không bao giờ rời khỏi thiết bị. Chỉ cần mạng để tải gói giọng; nếu muốn có thể nhúng sẵn 1 giọng trong APK.
>
> Giả định nguồn lực: 1–2 Android dev. Tổng thời gian đến bản phát hành đầu tiên khoảng **6–7 tháng**.

---

## 1. Kiến trúc tổng thể

```
 File sách ──► Import ──► Trích xuất text ──► Làm sạch & chuẩn hoá ──► Tách câu/đoạn
                              (parser)          (normalize tiếng Việt)      (chunk)
                                                                              │
         ┌────────────────────────────────────────────────────────────────────┘
         ▼
   TTS Engine (interface chung) ──► Bộ đệm audio (cache chunk .opus/.m4a) ──► Player (Media3)
     ├─ Android TextToSpeech (hệ thống)                                          │
     └─ Neural on-device (sherpa-onnx: Piper/VITS)                               ▼
                                                          Đồng bộ highlight câu đang đọc trên màn hình
```

Nguyên tắc chính:
- **Pipeline streaming:** tổng hợp trước N câu (prefetch) khi đang phát, không chờ render cả chương.
- **Một interface `TtsEngine`** để đổi engine mà không đụng tới UI/player.
- **Vị trí đọc tính theo câu** (chapterIndex + sentenceIndex), không theo thời gian audio. Nhờ vậy đổi giọng hay đổi tốc độ vẫn giữ đúng chỗ.

### Tech stack đề xuất

| Hạng mục | Lựa chọn |
|---|---|
| Ngôn ngữ / UI | Kotlin, Jetpack Compose, Material 3 |
| Kiến trúc | MVVM + Clean Architecture, multi-module, Hilt (DI), Coroutines/Flow |
| Phát audio nền | **Media3** (ExoPlayer + `MediaSessionService`): điều khiển ở lock screen, notification, tai nghe Bluetooth, Android Auto |
| Lưu trữ | Room (thư viện, tiến độ, bookmark), DataStore (cài đặt), WorkManager (pre-render, tải giọng) |
| EPUB / PDF | **Readium Kotlin Toolkit** (EPUB 2/3, PDF), hoặc tự parse EPUB (zip + OPF + XHTML qua Jsoup) |
| PDF trích text | **PdfBox-Android** (`com.tom-roush:pdfbox-android`) |
| MOBI / AZW3 | **libmobi** (C) qua JNI/NDK, chuyển sang HTML |
| OCR (PDF scan) | ML Kit Text Recognition hoặc Tesseract4Android + `vie.traineddata` |
| Tách câu | ICU `BreakIterator` (android.icu) cộng luật riêng cho tiếng Việt |
| Nhận diện ngôn ngữ | ML Kit Language ID (sách song ngữ, chèn tiếng Anh) |
| Neural TTS offline | **sherpa-onnx** (chạy model Piper/VITS dạng ONNX trên CPU). Chi tiết: [OFFLINE_TTS.md](OFFLINE_TTS.md) |

### Cấu trúc module

```
:app
:core:model  :core:database  :core:common  :core:designsystem
:feature:library  :feature:reader  :feature:player  :feature:settings  :feature:voices
:parser:api  :parser:epub  :parser:pdf  :parser:mobi  :parser:txt-docx-fb2
:tts:api  :tts:system  :tts:onnx
:text:normalizer-vi
```

---

## 2. Các phase

Mỗi phase có file riêng gồm công việc theo tuần, đầu ra và tiêu chí hoàn thành.

| Phase | Nội dung chính | Thời lượng | Tích luỹ | Kết quả |
|---|---|---|---|---|
| [**0. Nghiên cứu & PoC**](phases/phase-0-poc.md) | Khung project + CI, PoC parse EPUB/PDF, benchmark giọng Piper và Android TTS, bảng license | 3 tuần | ~3 tuần | Chốt giọng mặc định và cấu hình máy tối thiểu |
| [**1. MVP**](phases/phase-1-mvp.md) | Thư viện sách, parser EPUB/TXT/PDF, Android TTS, player chạy nền (Media3), highlight câu, bookmark, hẹn giờ tắt | 8 tuần | ~2.5 tháng | Nghe được sách, ổn định khi tắt màn hình |
| [**2. Giọng tự nhiên offline**](phases/phase-2-natural-voice.md) | Chuẩn hoá tiếng Việt, engine sherpa-onnx + Piper, quản lý giọng, cache, render trước, xuất M4B | 8 tuần | ~4.5 tháng | **Beta** trên Google Play |
| [**3. Định dạng & thêm giọng**](phases/phase-3-formats-voices.md) | MOBI/AZW3, DOCX/FB2/HTML/RTF, OCR + bố cục PDF, thêm giọng, tự đổi giọng theo ngôn ngữ | 6 tuần | ~6 tháng | Mở được ≥ 95% sách không DRM |
| [**4. Hoàn thiện & phát hành**](phases/phase-4-release.md) | Android Auto, widget, accessibility, test nhiều hãng máy, trang Google Play | 4 tuần | **~7 tháng** | **Phát hành Production** |
| [**5. Sau phát hành**](phases/phase-5-post-launch.md) | Giọng tự train, đa giọng nhân vật, ngữ điệu, dịch on-device, sao lưu, OPDS | liên tục | — | Cải tiến theo phản hồi người dùng |

```
Tháng:    1        2        3        4        5        6        7
Phase 0  ███
Phase 1     ████████
Phase 2             ████████  ← beta
Phase 3                     ██████   (song song: thu âm giọng riêng)
Phase 4                           ████  ← phát hành
Phase 5                               ──────────────►
```

---

## 3. Rủi ro & cách giảm thiểu

| Rủi ro | Mức độ | Giảm thiểu |
|---|---|---|
| Giọng Việt offline chưa đủ tự nhiên (không có cloud để dự phòng) | **Rất cao** | Đầu tư mạnh vào normalizer và từ điển phát âm; train giọng riêng sớm (từ Phase 3); theo dõi model on-device mới |
| PDF trích text lộn xộn | Cao | Heuristic bố cục, cho người dùng xem và sửa text, fallback OCR |
| App bị hệ điều hành kill khi chạy nền | Trung bình | Foreground service đúng chuẩn, Media3, hướng dẫn tắt tối ưu pin theo hãng |
| Nóng máy / hao pin khi chạy neural | Trung bình | Render trước khi sạc, model kích thước nhỏ cho máy yếu, tự chuyển về TTS hệ thống |
| Dung lượng app / gói giọng lớn | Trung bình | Không nhúng giọng vào APK, tải theo nhu cầu (hoặc Play Asset Delivery); dùng model int8 |
| **Bản quyền & DRM** | Cao | Chỉ hỗ trợ file không DRM; **không** tích hợp gỡ DRM; không có tính năng chia sẻ audio sinh ra; ghi rõ "chỉ dùng cho mục đích cá nhân" |
| License model giọng | Trung bình | Lập danh sách license, chỉ dùng model cho phép thương mại (hoặc mua bản quyền) |

---

## 4. Bắt đầu
Xem [Phase 0 — Nghiên cứu & PoC](phases/phase-0-poc.md), tuần 1.
