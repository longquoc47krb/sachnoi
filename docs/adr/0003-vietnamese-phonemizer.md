# ADR 0003 — Bộ chuyển chữ thành âm vị tiếng Việt thay cho espeak-ng

- **Trạng thái:** Đã chấp nhận (chờ xác nhận pháp lý, xem cuối trang)
- **Ngày:** 2026-11-29
- **Liên quan:** [ADR 0002](0002-default-voice-and-device-requirements.md), mục 3

## Bối cảnh
Giọng Piper `vi_VN` được train trên âm vị do espeak-ng (giọng `vi`) sinh ra. espeak-ng dùng license GPL-3.0, và sherpa-onnx từ bản 2.0 đã gỡ nó ra. Muốn phát hành mà không mở mã nguồn theo GPL, app phải tự tạo ra **đúng** chuỗi âm vị đó.

## Đo đạc
- Phiên âm tiếng Việt của espeak-ng **không phụ thuộc ngữ cảnh**. Trên 400 câu (5.329 âm tiết) của *Tắt đèn*, đọc từng âm tiết riêng cho kết quả giống hệt đọc trong câu, 100%, kể cả dấu nhấn `ˈ`/`ˌ`.
- Vì vậy chỉ cần một **bảng tra theo âm tiết**:
  - (mọi phụ âm đầu × mọi vần × 6 thanh, chính tả chuẩn, cả 2 kiểu "hòa"/"hoà") ∪ (âm tiết có thật trong văn bản test);
  - kết quả: **18.654 âm tiết**, 287 KB.
- **Độ phủ trên văn bản chưa dùng để sinh bảng** (tài liệu của dự án): 99,97%. Âm tiết duy nhất thiếu là từ viết tắt "đh", vốn đã được normalizer xử lý.
- **Golden test:** 498 câu từ 3 cuốn sách. **495/495 câu tiếng Việt khớp tuyệt đối từng ký tự.** 3 câu có tên nước ngoài thì espeak chuyển sang âm vị tiếng Anh (`(en)…(vi)`), giọng Việt không đọc được kiểu này, nên app đánh vần theo chữ cái.
- **Bộ ký hiệu:** mọi âm vị trong bảng đều có trong `tokens.txt` của `vi_VN-vais1000-medium` (154 ký hiệu).
- **Trên máy** (OPPO Find X8, 2 luồng): RTF 0,092 với sherpa-onnx 2.0.3, so với 0,118 khi dùng espeak.

## Quyết định
1. Module `:text:phonemizer-vi` (JVM): `VietnamesePhonemizer` tra bảng `vi_syllables.tsv`, ghép giống piper-phonemize (cách nhau bằng dấu cách, dấu câu mệnh đề gắn vào từ trước, xuất NFD). Nó cũng xử lý từ có gạch nối ("Á-đông" → một từ) và chữ dính do lỗi gõ ("cuộcNhững" → tách ra).
2. sherpa-onnx **2.0.3** (không còn espeak-ng). Âm vị truyền vào qua `GenerationConfig.phonemeCodepoints`. Thư mục `espeak-ng-data` không còn cần.
3. **Chỉ dùng `vi_VN-vais1000-medium`** (fp32/int8). Hai giọng cũ `vivos` và `25hours_single` có bộ ký hiệu 130, không chứa chữ số thanh điệu (`2 4 5 6`), tức được train với cách ghi thanh khác, nên không được bật. Dù sao 2 giọng này cũng không dùng thương mại được.
4. Bảng và golden data được sinh lại trên máy dev bằng `tools/phonemizer/` (venv có `espeakng-loader`). espeak-ng **không** được đóng gói vào app.

## Hệ quả
- App không còn chứa mã GPL. Bảng âm tiết là **dữ liệu sinh ra từ việc chạy espeak-ng**, không phải mã nguồn của nó.
- **Cần người có chuyên môn xác nhận** rằng bảng sinh từ output của một chương trình GPL không bị coi là tác phẩm phái sinh. Theo thông lệ, output của chương trình GPL không thuộc phạm vi GPL, nhưng bảng này mã hoá rất sát luật phiên âm trong `vi_rules`/`vi_list` của espeak-ng. Nếu bị coi là phái sinh, phương án dự phòng là viết luật phiên âm độc lập từ mô tả âm vị học tiếng Việt, dùng chính golden test này để đo độ khớp, hoặc train giọng riêng với âm vị của mình (Phase 5A).
- Chuẩn đối chiếu là espeak-ng **upstream** (gói `espeakng-loader` 0.2.4), trong khi Piper train bằng **bản fork của rhasspy**. Có thể có khác biệt nhỏ chưa đo được; cách kiểm tra là nghe thử và chấm MOS.
- Tốc độ trên 2x: Piper đọc tới 2x, phần nhanh hơn co thời gian bằng Sonic (Media3), giữ nguyên cao độ.
