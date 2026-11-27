# Phase 0 · Tuần 2 — Kết quả PoC đọc sách

- **Ngày đo:** 2026-11-28
- **Máy:** OPPO Find X8 (PKB110), Android 17, ColorOS
- **Cách đo:** instrumentation test [`PocProbeTest`](../../app/src/androidTest/kotlin/app/sachnoi/poc/PocProbeTest.kt), chạy nền, không cần UI:

```bash
./gradlew :app:installDebug :app:installDebugAndroidTest
adb push testdata/books/epub/* testdata/books/pdf/* /sdcard/Android/data/app.sachnoi/files/books/
adb push testdata/tts-sample-vi.txt /sdcard/Android/data/app.sachnoi/files/
adb shell am instrument -w -e class app.sachnoi.poc.PocProbeTest app.sachnoi.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/app.sachnoi/files/reports/
```

> Lưu ý khi đẩy file: **không** dùng `adb shell mkdir` để tạo thư mục con trong `Android/data/app.sachnoi/files/`. Thư mục do `shell` tạo thì app không đọc được. Đẩy file thẳng vào `books/` (thư mục do app tạo).

## 1. Parse sách + tách câu (trên điện thoại)

| File | Chương | Ký tự | Câu | Thời gian | Ghi chú |
|---|---:|---:|---:|---:|---|
| 01-tatden-vi-text.pdf (141 trang) | 15 | 165.003 | 3.204 | 10,7 s | Không có outline → mỗi 10 trang một phần. Nối dòng đúng |
| 02-cdc-mmwr-en-2col.pdf | 3 | 70.010 | 699 | 1,1 s | 2 cột đọc đúng thứ tự cột; header/bảng vẫn lẫn vào |
| 03-phepvesinh-vi-scan.pdf | 4 | 0 | 0 | 0,2 s | Scan → rỗng, đúng dự kiến (OCR ở Phase 3) |
| 04-tatden-vi-nfd-header-footer.pdf | 3 | 28.266 | 492 | 0,9 s | Chrome ghi ToUnicode dạng NFC → file này **không** test được NFD. Header/footer lặp lại chưa lọc |
| 05-totam-vi-2col.pdf | 1 | 23.457 | 245 | 0,6 s | 2 cột tiếng Việt đọc đúng |
| 06-bondaypheptoan-vi-scan-ocr-layer.pdf | 19 | 0 | 0 | 0,3 s | **Không lấy được lớp OCR** của Internet Archive. Cần điều tra ở Phase 1 |
| 01-truyenkieu-vi-verse.epub | 3 | 108.825 | 3.297 | 0,5 s | Mỗi câu thơ thành 1 câu. Còn số dòng ("5 Lạ gì…") |
| 02-tatden-vi.epub | 31 | 166.112 | 3.038 | 0,4 s | |
| 03-totam-vi-partial.epub | 4 | 24.468 | 223 | 0,03 s | |
| 04-alice-en-epub3-images.epub | 15 | 161.662 | 1.753 | 0,2 s | |
| 05-pride-en-epub2.epub | 17 | 733.168 | 6.765 | 0,9 s | EPUB 2 / NCX: 63 mục TOC → 17 file |
| 06-artofwar-en-standardebooks.epub | 28 | 422.446 | 3.927 | 0,6 s | |
| 07-lucvantien-vi-nearly-empty.epub | 3 | 1.373 | 21 | 0,02 s | Không crash |

**Kết luận:**
- EPUB (zip + Jsoup) nhanh, đủ dùng: mở và tách câu cả cuốn < 1 s.
- PdfBox-Android đọc lớp text tốt kể cả 2 cột, nhưng chậm (~75 ms/trang). Phải trích theo chương, chạy nền và cache kết quả (Phase 1).
- Việc cho Phase 1:
  - bỏ trang đầu/cuối dạng giấy phép, mục lục (Wikisource, Gutenberg);
  - lọc header/footer lặp lại trong PDF;
  - tìm hiểu vì sao lớp OCR của file 06 không ra text;
  - tạo một PDF NFD thật để test.

## 2. Android TextToSpeech tiếng Việt

| Engine | Tiếng Việt | Ghi chú |
|---|---|---|
| `com.oplus.ttsaccessibilityengine` (**mặc định** trên ColorOS) | **Không hỗ trợ** (`LANG_NOT_SUPPORTED`) | Tự chọn giọng tiếng Trung → đọc sai hoàn toàn |
| `com.google.android.tts` | Có. 5 giọng offline: `vi-vn-x-{gft,vic,vid,vie,vif}-local` | Cần chọn rõ giọng `-local` |

→ `SystemTts` **không được** dùng engine mặc định một cách mù quáng. Nó thử engine mặc định trước, không có tiếng Việt thì thử các engine khác, rồi ưu tiên giọng `-local`.

Benchmark `synthesizeToFile` với đoạn mẫu 33 câu, giọng `vi-vn-x-vid-local`:

| Chỉ số | Kết quả | Mục tiêu |
|---|---|---|
| Câu đầu (11 ký tự) | 72 ms | < 1 s ✅ |
| RTF điển hình | 0,027–0,05 | < 0,3 ✅ |
| Sự cố | Câu #28 **treo > 60 s**, 4 câu sau lỗi theo. Lần đo trước (giọng `vi-VN-language`) cũng treo ở 2 câu (51 s, 10 s) | ❌ |

Nghi vấn: ColorOS đóng băng/giới hạn tiến trình Google TTS khi nó chạy nền (log có `osense.compress`). Engine là một app riêng nên app mình không kiểm soát được.

**Hệ quả cho thiết kế:**
- Fallback Android TTS cần **watchdog**: một câu quá N giây thì khởi tạo lại engine và đọc lại từ câu đó.
- Thêm lý do để dùng **engine neural chạy trong process của app** (sherpa-onnx, tuần 3), vì ít phụ thuộc vào chính sách nền của hãng.

## 3. Chưa làm được trong tuần 2
- [ ] **Đọc với màn hình tắt** (`MediaSessionService` + `TtsPlayer`): cần thử tay trên máy. Mở tab **Đọc** → chọn sách → **Đọc** → tắt màn hình 10–15 phút.
- [ ] Nghe thử chất lượng 5 giọng Google (file WAV nằm ở `reports/android-tts-wav/`).
