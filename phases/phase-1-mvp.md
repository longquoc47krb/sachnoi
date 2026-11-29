# Phase 1 — MVP

**Thời lượng:** 8 tuần · **Phụ thuộc:** [Phase 0](phase-0-poc.md) · **Phase tiếp theo:** [Phase 2 — Giọng tự nhiên offline](phase-2-natural-voice.md)

## Mục tiêu
Nghe được sách EPUB/TXT/PDF (có text) bằng giọng Android TTS, ổn định khi chạy nền.

## Công việc theo tuần

### Tuần 1–2 — Dữ liệu & thư viện sách
- [x] Room schema: `Book`, `Chapter`, `ReadingPosition(chapterIndex, sentenceIndex)`, `Bookmark`. _(+ `toc_entries`; schema xuất ở `core/database/schemas`)_
- [x] Import qua Storage Access Framework, giữ quyền truy cập file lâu dài (`takePersistableUriPermission`), hoặc copy file vào bộ nhớ app. _(copy vào app, chống trùng bằng SHA-256)_
- [x] Đọc metadata (tên, tác giả, ảnh bìa); màn hình thư viện dạng lưới/danh sách, tìm kiếm, sắp xếp.

### Tuần 3 — Parser EPUB & TXT
- [x] `:parser:api`: interface `BookParser` trả về mục lục và text từng chương (lazy, không load cả sách vào RAM).
- [x] EPUB 2/3: đọc OPF, spine, TOC (NCX hoặc nav).
- [x] TXT: tự nhận encoding (UTF-8 / UTF-16 / Windows-1258), tự chia chương theo mẫu "Chương …".
- [ ] Tách câu, cache kết quả tách câu vào DB hoặc file.

### Tuần 4 — Parser PDF & làm sạch text
- [x] Trích text theo trang (PdfBox-Android), chạy nền, có tiến độ. _(cache chữ theo chương; thư viện hiện “Đang chuẩn bị …%”)_
- [x] Bỏ header/footer và số trang lặp lại; nối từ bị gạch nối cuối dòng; gộp dòng bị ngắt cứng.
- [x] Chuẩn hoá Unicode về NFC.

### Tuần 5–6 — Player chạy nền
- [x] `:tts:api`: interface `TtsEngine`; `:tts:system`: cài đặt bằng Android `TextToSpeech`. _(`SystemTtsEngine`: synthesizeToFile → PCM)_
- [x] Media3 `MediaSessionService` (foreground service type `mediaPlayback`) và một `SimpleBasePlayer` bọc engine TTS. _(pipeline producer/consumer + watchdog)_
- [x] Play/pause, câu trước/sau, chương trước/sau; notification và điều khiển ở màn hình khoá; nút trên tai nghe Bluetooth. _(service tự sang chương sau; chờ thử trên máy)_
- [x] Xử lý audio focus, cuộc gọi đến, rút tai nghe (`ACTION_AUDIO_BECOMING_NOISY`). _(chờ thử trên máy)_
- [x] Tốc độ 0.5x–3x, cao độ, chọn giọng. _(màn Cài đặt, lưu bằng DataStore)_

### Tuần 7 — Màn hình đọc
- [x] Hiển thị text chương, highlight và tự cuộn tới câu đang đọc. _(theo đoạn văn)_
- [x] Chạm vào câu để đọc từ câu đó.
- [x] Cỡ chữ, font, theme sáng/tối/sepia. _(+ giãn dòng; nút “Aa”)_

### Tuần 8 — Hoàn thiện MVP
- [x] Mục lục, tự lưu vị trí, bookmark. _(mục lục lồng nhau theo TOC của sách; tab “Đánh dấu”)_
- [x] Hẹn giờ tắt: sau X phút hoặc hết chương. _(chạy trong service)_
- [ ] Sửa lỗi, test trên các máy ở Phase 0. _(mới có OPPO Find X8)_

## Tiêu chí hoàn thành
- [ ] Nghe liên tục 2 giờ khi tắt màn hình, không bị dừng. _(chờ thử: bật hẹn giờ 2 giờ không có; dùng 1 giờ × 2 hoặc tắt hẹn giờ)_
- [x] Mở lại app tiếp tục đúng câu đang nghe. _(người dùng xác nhận trên máy)_
- [x] Mở được toàn bộ EPUB/TXT/PDF có text trong bộ sách test. _(corpus test: 7 EPUB, 2 TXT, 4 PDF có text; 2 PDF scan cần OCR ở Phase 3)_
- [x] Unit test cho parser và bộ tách câu.
