# Phase 2 — Giọng tự nhiên offline

**Thời lượng:** 8 tuần · **Phụ thuộc:** [Phase 1](phase-1-mvp.md) · **Phase tiếp theo:** [Phase 3 — Định dạng & giọng](phase-3-formats-voices.md)

Thiết kế kỹ thuật chi tiết: [OFFLINE_TTS.md](../OFFLINE_TTS.md).

## Mục tiêu
Giọng đọc nghe "như người thật", không cần mạng. Cuối phase phát hành **beta**.

## Công việc theo tuần

### Tuần 1–2 — Chuẩn hoá tiếng Việt (`:text:normalizer-vi`)
- [x] Số (đếm, thứ tự, thập phân, số La Mã), ngày giờ, đơn vị, tiền tệ, phần trăm.
- [x] Từ điển viết tắt; từ điển phiên âm từ mượn tiếng Anh. _(+ đánh vần chữ viết tắt in hoa)_
- [x] Dấu câu → độ dài khoảng ngắt; tiêu đề chương đọc chậm hơn, ngắt dài hơn. _(ngắt dài hơn; chưa đọc chậm hơn)_
- [x] Thống nhất kiểu đặt dấu thanh theo model. _(`ToneStyle.toOld/toNew`; chọn kiểu khi tích hợp Piper)_
- [x] Bộ test 500+ trường hợp. _(161 ca viết tay + kiểm tra đọc ngược 0–100.000 và 20.000 số ngẫu nhiên)_

### Tuần 3–4 — Engine neural
- [x] `:tts:onnx`: tích hợp sherpa-onnx + Piper, ~~copy `espeak-ng-data` từ assets ra filesystem~~ _(sherpa-onnx 2.0.3 + `:text:phonemizer-vi`, không còn espeak-ng — ADR 0003)_
- [x] Pipeline producer/consumer: Channel, prefetch 3–5 câu, huỷ khi seek hoặc đổi giọng. _(làm từ Phase 1)_
- [x] Phát PCM qua AudioTrack bên trong `SimpleBasePlayer`; time-stretch bằng Sonic khi tốc độ > 2x.
- [x] Cắt câu dài hơn ~300 ký tự ở dấu phẩy hoặc chấm phẩy. _(`SentenceSplitter`, từ Phase 0)_

### Tuần 5 — Quản lý giọng đọc
- [x] Danh sách giọng: nghe thử, tải xuống (WorkManager, tải tiếp khi bị gián đoạn, kiểm tra checksum), xoá.
- [x] Hiển thị dung lượng và cấu hình máy khuyến nghị cho từng giọng.
- [x] Từ điển phát âm do người dùng tự thêm.

### Tuần 6 — Cache & render trước
- [x] Cache audio Opus theo khoá `hash(text|voiceId|speed)`, giới hạn dung lượng theo LRU. _(`:audio:cache`, khoá có thêm pitch; Android 10+)_
- [x] Render trước cả chương hoặc cả sách khi đang sạc (`requiresCharging`). _(`PrerenderWorker`, nút "Tải trước" trong màn đọc)_

> **Tuần 7–8 tạm bỏ qua** (theo quyết định ngày 29/11/2026, chuyển thẳng sang Phase 3); sẽ quay lại trước khi phát hành.

### Tuần 7 — Hiệu năng & pin
- [ ] Đo RTF lúc chạy; nếu không đọc kịp thì tự chuyển sang model nhẹ hơn hoặc sang Android TTS.
- [ ] Theo dõi `thermalStatus`, máy nóng thì giảm số thread.
- [ ] Dùng model int8; chọn model mặc định theo RAM.

### Tuần 8 — Xuất audio & beta
- [ ] Xuất chương hoặc cả sách ra M4B (có chapter marker) hoặc MP3, chỉ cho mục đích cá nhân.
- [ ] Phát hành beta nội bộ / closed beta trên Google Play.

## Tiêu chí hoàn thành
- [ ] MOS ≥ 3.8/5 cho giọng mặc định (20+ người nghe).
- [ ] Không có khoảng lặng bất thường giữa các câu trên máy tầm trung.
- [ ] Câu đầu phát trong < 1 giây; pin tiêu hao < 8%/giờ khi tắt màn hình.
- [ ] Normalizer qua toàn bộ bộ test.
