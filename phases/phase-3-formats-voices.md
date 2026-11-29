# Phase 3 — Mở rộng định dạng & thêm giọng offline

**Thời lượng:** 6 tuần · **Phụ thuộc:** [Phase 2](phase-2-natural-voice.md) · **Phase tiếp theo:** [Phase 4 — Phát hành](phase-4-release.md)

## Mục tiêu
Mở được hầu hết sách người dùng có, và có nhiều giọng để chọn.

## Công việc theo tuần

### Tuần 1–2 — MOBI / AZW3
- [x] ~~Build libmobi bằng NDK (arm64-v8a, armeabi-v7a), viết lớp JNI.~~ _(thay bằng bộ đọc Kotlin thuần `:parser:mobi`, xem [ADR 0004](../docs/adr/0004-mobi-reader-in-kotlin.md))_
- [x] Chuyển MOBI/KF8 sang HTML, dùng lại pipeline của EPUB.
- [x] Phát hiện file có DRM và báo "không hỗ trợ file có DRM". **Không** gỡ DRM. _(cả KFX/Topaz cũng báo chưa hỗ trợ)_

### Tuần 3 — Các định dạng khác _(tạm bỏ qua, 29/11/2026)_
- [ ] DOCX (parse `word/document.xml`), FB2 (XML), HTML, RTF.
- [ ] Mỗi định dạng có test bằng file mẫu.

### Tuần 4–5 — PDF khó
- [x] Nhận diện bố cục: nhiều cột, bỏ bảng, chú thích chân trang, hình. _(`PdfLayout`)_
- [x] OCR cho PDF scan (ML Kit hoặc Tesseract + `vie.traineddata`), chạy nền theo trang, có tiến độ. _(Tesseract4Android + tessdata_fast `vie` đóng gói sẵn; CER 2,9% trên bản scan rõ)_
- [x] Cho người dùng xem và sửa text đã trích hoặc OCR.

### Tuần 6 — Thêm giọng
- [x] Thêm giọng nam/nữ, giọng miền (nếu có model đúng license), giọng tiếng Anh. _(Tiếng Anh: giọng offline của Android TTS. Giọng Việt: chỉ vi_VN-vais1000 khớp bộ âm vị; các model vi khác (vivos, 25hours) khác bộ âm vị và không dùng thương mại được, nên thay vào đó có **thêm giọng từ file .zip** cho giọng tự train.)_
- [x] Nhận diện ngôn ngữ từng đoạn (ML Kit Language ID), tự đổi sang giọng phù hợp. _(`LanguageGuesser` tự viết thay ML Kit: Việt/Anh theo chữ cái đặc trưng tiếng Việt và từ chức năng tiếng Anh, theo câu, câu mơ hồ theo câu trước.)_
- [ ] (Tuỳ chọn, bỏ qua) Google Play Billing: mua một lần để mở khoá giọng hoặc tính năng nâng cao.

### Chạy song song — Chuẩn bị giọng riêng
- [ ] Tìm và ký hợp đồng với người đọc, hoặc mua dataset có license thương mại.
- [ ] Thu âm 10–30 giờ; chuẩn bị bản transcript đã chuẩn hoá.
(Việc train làm ở [Phase 5](phase-5-post-launch.md).)

## Tiêu chí hoàn thành
- [ ] Mở được ≥ 95% file trong bộ sách test (không tính file có DRM).
- [ ] OCR trên PDF scan tiếng Việt: tỉ lệ lỗi ký tự < 5% với bản scan rõ.
- [ ] Sách song ngữ tự đổi giọng đúng ngôn ngữ.
