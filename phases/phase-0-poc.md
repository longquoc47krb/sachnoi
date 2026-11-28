# Phase 0 — Nghiên cứu & PoC

**Thời lượng:** 3 tuần · **Phụ thuộc:** không · **Phase tiếp theo:** [Phase 1 — MVP](phase-1-mvp.md)

## Mục tiêu
Kiểm chứng các rủi ro kỹ thuật lớn nhất trước khi làm thật: parse được sách, giọng Việt offline đủ nghe, máy tầm trung chạy kịp.

## Công việc theo tuần

### Tuần 1 — Khung dự án
- [x] Tạo project Kotlin + Jetpack Compose, cấu trúc multi-module (`:app`, `:core:*`, `:parser:*`, `:tts:*`, `:feature:*`).
- [x] Thiết lập Hilt, version catalog (`libs.versions.toml`), ktlint/detekt. _(chỉ ktlint + Android Lint, xem ADR 0001)_
- [ ] CI (GitHub Actions): build, lint, unit test cho mỗi PR. _(workflow đã viết, chờ push lên GitHub)_
- [x] Gom **bộ sách test**: 5 EPUB, 5 PDF (gồm 1 PDF scan, 1 PDF 2 cột), 2 MOBI, 2 TXT khác encoding, 1 DOCX. Chỉ dùng sách public domain hoặc sách của mình. _(xem [testdata/README.md](../testdata/README.md))_

### Tuần 2 — PoC đọc sách
- [x] Parse EPUB ra danh sách chương và câu (Readium hoặc zip + Jsoup). _(zip + Jsoup)_
- [x] Trích text từ PDF có lớp text (PdfBox-Android).
- [x] Tách câu bằng ICU `BreakIterator`.
- [x] Đọc bằng Android `TextToSpeech` trong một `MediaSessionService`; kiểm tra tắt màn hình vẫn đọc tiếp. _(xem [kết quả tuần 2](../docs/poc/phase0-week2-results.md))_

### Tuần 3 — Benchmark giọng offline
- [x] App demo: ô nhập text, chọn engine/giọng, nút phát, hiển thị RTF, độ trễ câu đầu và RAM. _(tab Giọng)_
- [x] Tích hợp sherpa-onnx với 3 model Piper `vi_VN`, so sánh với gói giọng Việt của Android TTS. _(xem [kết quả tuần 3](../docs/poc/phase0-week3-results.md))_
- [ ] Đo trên 3 máy (yếu / tầm trung / mạnh); dùng 1 đoạn văn mẫu khoảng 500 từ có số, ngày, viết tắt. _(mới có máy mạnh — OPPO Find X8)_
- [ ] 5 người nghe chấm điểm 1–5 cho từng giọng.
- [x] Lập **bảng license** cho từng model và từng dataset gốc. _(xem [license-table.md](../docs/poc/license-table.md))_

## Đầu ra
- Khung project chạy được và CI xanh.
- Tài liệu quyết định kỹ thuật (ADR): parser cho từng định dạng, giọng mặc định, cấu hình máy tối thiểu cho từng model.
- Bảng benchmark và bảng license.

## Tiêu chí hoàn thành
- [ ] Có ít nhất 1 giọng Piper đạt RTF < 0.3 trên máy tầm trung **và** được phép dùng thương mại.
- [ ] Nếu không có giọng nào đạt: chốt phương án thay thế (Android TTS làm mặc định + đưa việc train giọng riêng lên sớm hơn).
