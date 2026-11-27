# Bảng license — giọng đọc và thư viện TTS (Phase 0)

- **Ngày kiểm tra:** 2026-11-28
- **Lưu ý:** đây là ghi chú kỹ thuật, **không phải tư vấn pháp lý**. Trước khi phát hành thương mại cần người có chuyên môn xác nhận lại các dòng "Cần xác minh" và mục GPL.

## 1. Model giọng Việt

| Model | Dataset gốc | License dataset | Base model (fine-tune từ) | Dùng thương mại? |
|---|---|---|---|---|
| `vi_VN-vais1000-medium` (Piper) | VAIS-1000 (IEEE DataPort, DOI 10.21227/H2B887): ~1.000 câu, 1 người đọc giọng Bắc | **CC BY 4.0** (trang dataset link tới creativecommons.org/licenses/by/4.0) | `en_US hifi_tts_92` (dataset Hi-Fi TTS, CC BY 4.0) | **Có thể**, với điều kiện ghi công (attribution) cả VAIS-1000 và Hi-Fi TTS. Cần xác minh thêm quyền giọng nói của người đọc |
| `vi_VN-25hours_single-low` (Piper) | "InfoRe Technology 1", 25 giờ, 1 người đọc | **Unknown** (model card ghi "License: Unknown") | `en_US ryan` (low) | **Không**, cho tới khi có văn bản license từ InfoRe |
| `vi_VN-vivos-x_low` (Piper) | VIVOS (AILAB, ĐH KHTN TP.HCM), 65 người đọc | **CC BY-NC-SA 4.0** | Train từ đầu | **Không** (NC: cấm thương mại; SA: bản phái sinh phải cùng license) |
| Google TTS (`com.google.android.tts`), giọng `vi-vn-x-*-local` | — | Dịch vụ của hệ thống. App chỉ gọi API Android, không phân phối model | — | Gọi API thì **được**. Không đóng gói/phân phối lại audio sinh ra |
| Meta MMS-TTS `vie` | — | CC BY-NC 4.0 | — | **Không** (không benchmark) |

## 2. Thư viện chạy trên máy

| Thành phần | License | Ghi chú |
|---|---|---|
| sherpa-onnx | Apache-2.0 | |
| onnxruntime (trong AAR sherpa-onnx) | MIT | |
| **espeak-ng** (biên dịch sẵn trong `libsherpa-onnx-*.so` bản ≤ 1.13.8) + `espeak-ng-data/` | **GPL-3.0-or-later** | Piper cần nó để chuyển chữ thành âm vị. sherpa-onnx **v2.0.0 đã gỡ** espeak-ng (PR #4055). Phát hành app có espeak-ng thì phải tuân thủ GPL-3.0 (công bố mã nguồn toàn app…) |
| Jsoup | MIT | Parser EPUB |
| PdfBox-Android | Apache-2.0 | Parser PDF |
| AndroidX / Media3 | Apache-2.0 | |

## 3. Kết luận license
1. **Chỉ có `vais1000-medium` là ứng viên thương mại** trong 3 giọng Piper. 2 giọng còn lại chỉ dùng để so sánh nội bộ.
2. **espeak-ng (GPL-3.0) là rào cản lớn hơn license giọng.** Có 3 hướng cho Phase 2:
   - (a) Mở mã nguồn app theo GPL-3.0.
   - (b) Dùng sherpa-onnx ≥ 2.0 và **tự viết bộ chuyển chữ thành âm vị tiếng Việt** sinh đúng bộ ký hiệu IPA mà model Piper dùng. Chữ quốc ngữ khá đều nên làm được, nhưng phải khớp với cách espeak-ng phiên âm.
   - (c) **Train giọng riêng** nhận thẳng ký tự hoặc âm vị do mình định nghĩa, không cần espeak. Hướng này khớp với Phase 5A.
   
   Xem ADR 0002.
3. Ghi công (CC BY) phải hiện trong màn hình "Giấy phép" của app.
