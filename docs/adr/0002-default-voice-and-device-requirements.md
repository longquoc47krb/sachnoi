# ADR 0002 — Giọng mặc định và cấu hình máy tối thiểu

- **Trạng thái:** Đề xuất (chờ đo máy tầm trung và kết quả nghe thử)
- **Ngày:** 2026-11-28
- **Dữ liệu:** [kết quả tuần 2](../poc/phase0-week2-results.md), [kết quả tuần 3](../poc/phase0-week3-results.md), [bảng license](../poc/license-table.md)

## Bối cảnh
Tiêu chí hoàn thành Phase 0: *"Có ít nhất 1 giọng Piper đạt RTF < 0,3 trên máy tầm trung **và** được phép dùng thương mại. Nếu không có giọng nào đạt: Android TTS làm mặc định và đưa việc train giọng riêng lên sớm hơn."*

Kết quả đo:
- **Tốc độ:** `vais1000-medium` (fp32) đạt RTF 0,118 trên máy mạnh với 2 luồng. Máy tầm trung **chưa đo**.
- **License giọng:** chỉ `vais1000-medium` dùng thương mại được (CC BY 4.0, cần ghi công). `25hours_single` chưa rõ license, `vivos` là CC BY-NC-SA.
- **License thư viện:** giọng Piper cần **espeak-ng (GPL-3.0)** để chuyển chữ thành âm vị. sherpa-onnx ≥ 2.0 đã gỡ espeak-ng, nên mình đang ghim bản 1.13.8. Phát hành bản có espeak-ng thì cả app phải tuân thủ GPL-3.0.
- **Android TTS:** Google TTS có 5 giọng Việt offline, RTF khoảng 0,03, nhưng (1) engine mặc định của ColorOS không có tiếng Việt, và (2) thỉnh thoảng treo hơn 60 s.

→ Tiêu chí **chưa đạt trọn vẹn**: tốc độ đạt trên máy mạnh, license giọng đạt, nhưng vướng GPL của espeak-ng và chưa đo máy tầm trung.

## Quyết định
1. **MVP (Phase 1): Android TTS là engine mặc định.**
   - `SystemTts` tự chọn engine có tiếng Việt và ưu tiên giọng `-local`.
   - Thêm **watchdog**: một câu quá ~10 s chưa xong thì khởi tạo lại engine và đọc lại từ câu đó.
   - Nếu máy không có giọng Việt: hướng dẫn cài Google TTS và tải gói giọng Việt.
2. **Giọng neural mặc định (Phase 2): `vi_VN-vais1000-medium`, fp32, 2 luồng** (4 luồng trên máy ≥ 8 nhân khi không nóng).
   - **Không dùng int8 làm mặc định.** Trên CPU ARMv9 nó chậm hơn 2,5 lần, chỉ dùng khi thiếu dung lượng.
   - `25hours_single` và `vivos` chỉ dùng để so sánh nội bộ, **không phân phối**.
3. **Bỏ phụ thuộc espeak-ng trước khi phát hành:** Phase 2 viết **bộ chuyển chữ thành âm vị tiếng Việt** trong `:text:normalizer-vi`. Nó sinh đúng chuỗi âm vị mà model Piper `vi` dùng (cùng `tokens.txt`), rồi chạy với sherpa-onnx ≥ 2.0 qua `GenerationConfig.phonemeCodepoints`.
   - Trong lúc phát triển, dùng espeak-ng **chỉ làm chuẩn so sánh** trên máy dev và CI. Nó không được đóng gói vào app.
   - Tiêu chí: ≥ 99% từ trong bộ test cho ra âm vị giống espeak-ng. Phần còn lại được nghe thử và chấp nhận.
   - Nếu không đạt sau 2 tuần: chuyển sang **train giọng riêng** nhận thẳng ký tự (Phase 5A làm sớm hơn), hoặc chấp nhận GPL-3.0. Việc này cần quyết định ở cấp sản phẩm.
4. **Cấu hình máy tối thiểu (tạm thời, cần xác nhận trên máy tầm trung):**

   | Engine | RAM máy | CPU | Ghi chú |
   |---|---|---|---|
   | Android TTS (Google) | mọi máy Android 8+ | — | Cần giọng Việt offline đã tải |
   | Piper vais1000-medium fp32 | ≥ 4 GB (app dùng thêm ~320 MB) | ≥ 6 nhân, ARMv8.2+ | RTF đo được 0,12 với 2 luồng trên máy mạnh. Máy tầm trung ước lượng 0,25–0,4, **phải đo** |
   | Piper int8 | ≥ 3 GB | — | Chỉ khi thiếu bộ nhớ; chậm hơn |

   Lúc chạy: đo RTF theo câu. Nếu RTF trượt trung bình > 0,8 thì chuyển sang Android TTS (đã có trong OFFLINE_TTS.md).

## Hệ quả
- Phase 1 không bị chặn: dùng Android TTS kèm watchdog.
- Phase 2 thêm việc **bộ chuyển chữ thành âm vị tiếng Việt** (ước lượng 2 tuần). Rủi ro lớn nhất về license chuyển thành rủi ro kỹ thuật, kiểm soát được.
- Cần một máy tầm trung (Snapdragon 6xx / Helio G9x, RAM 4 GB) để xác nhận bảng cấu hình. Đây là điều kiện để chuyển ADR này sang "Đã chấp nhận".
- Màn hình "Giấy phép" trong app phải ghi công VAIS-1000 và Hi-Fi TTS (CC BY 4.0).
