# Bộ sách test

File sách **không commit vào git** (xem `.gitignore`). Muốn tạo lại `testdata/books/` thì chạy:

```bash
bash testdata/tools/fetch_testdata.sh
```

Script tải file từ nguồn gốc và sinh các file còn thiếu bằng [`gen_testdata.py`](tools/gen_testdata.py). Cần `curl`, Python 3 có `python-docx`, và Google Chrome (để in HTML ra PDF).

Tất cả đều là tác phẩm public domain. Chỉ dùng để test nội bộ, **không đóng gói vào app**.

## Danh sách

| File | Kiểm tra gì | Nguồn | Bản quyền |
|---|---|---|---|
| `epub/01-truyenkieu-vi-verse.epub` | EPUB 3 tiếng Việt, **thơ lục bát** (ngắt dòng, câu dài) | Wikisource vi (ws-export) | Nguyễn Du († 1820), public domain |
| `epub/02-tatden-vi.epub` | EPUB 3 tiếng Việt, tiểu thuyết 27 chương, có font nhúng | Wikisource vi | Ngô Tất Tố († 1954), public domain ở VN |
| `epub/03-totam-vi-partial.epub` | EPUB tiếng Việt chưa đủ chương (Wikisource mới có chương 1) | Wikisource vi | Hoàng Ngọc Phách († 1973), public domain ở VN từ 2024 |
| `epub/04-alice-en-epub3-images.epub` | EPUB 3 có ảnh minh hoạ, mục lục dạng `nav` | Project Gutenberg #11 | Public domain |
| `epub/05-pride-en-epub2.epub` | **EPUB 2**, mục lục dạng NCX, sách dài | Project Gutenberg #1342 | Public domain |
| `epub/06-artofwar-en-standardebooks.epub` | EPUB 3 từ nguồn khác (Standard Ebooks), semantic markup | Standard Ebooks | CC0 / public domain |
| `epub/07-lucvantien-vi-nearly-empty.epub` | Ca biên: EPUB hợp lệ nhưng gần như không có nội dung | Wikisource vi | Nguyễn Đình Chiểu († 1888) |
| `pdf/01-tatden-vi-text.pdf` | PDF có lớp text, 1 cột, 141 trang, NFC | Tự sinh từ Wikisource (Chrome) | Như trên |
| `pdf/02-cdc-mmwr-en-2col.pdf` | PDF **2 cột** thật, có bảng, chú thích | CDC MMWR Vol. 72 No. 1 | Tài liệu chính phủ Mỹ, public domain |
| `pdf/03-phepvesinh-vi-scan.pdf` | PDF **scan không có lớp text** (35 trang, chữ quốc ngữ 1915) → cần OCR | Internet Archive `phep-ve-sinh` | Tác phẩm 1915: PD; bản scan CC BY-NC-ND 4.0 |
| `pdf/04-tatden-vi-nfd-header-footer.pdf` | PDF có text dạng **NFD (dấu tổ hợp)**, header/footer lặp lại mỗi trang | Tự sinh (Chrome) | Như trên |
| `pdf/05-totam-vi-2col.pdf` | PDF tiếng Việt **2 cột** | Tự sinh (Chrome) | Như trên |
| `pdf/06-bondaypheptoan-vi-scan-ocr-layer.pdf` | PDF scan **đã có lớp OCR** (text kém chất lượng), sách 1885 | Internet Archive `bon-day-phep-toan_202509` | Public domain |
| `mobi/01-alice-en-mobi6.mobi` | MOBI 6 (định dạng cũ) | Project Gutenberg #11 | Public domain |
| `mobi/02-alice-en-kf8.azw3` | AZW3 / KF8 | Standard Ebooks | CC0 / public domain |
| `txt/01-tatden-utf8.txt` | TXT UTF-8, LF, có tiêu đề "Chương I…XXVII" để test tự chia chương | Tự sinh | Như trên |
| `txt/02-tatden-cp1258.txt` | TXT **Windows-1258**, CRLF, dấu thanh tổ hợp (đúng kiểu cp1258) | Tự sinh | Như trên |
| `docx/01-tatden.docx` | DOCX có style Heading 1 cho từng chương | Tự sinh (python-docx) | Như trên |
| `reference/03-phepvesinh-archive-ocr.txt` | Text OCR của Internet Archive cho `pdf/03`, dùng để so sánh OCR (chưa phải ground truth chuẩn) | Internet Archive | Như `pdf/03` |

Chưa có: MOBI có DRM (để test báo lỗi DRM). Chỉ cần kiểm tra phát hiện cờ DRM, có thể tự tạo bằng cách sửa header một file MOBI ở Phase 3.

## Đoạn văn mẫu cho benchmark TTS
[`tts-sample-vi.txt`](tts-sample-vi.txt): 542 từ, **commit vào git**. Có số, ngày, giờ, tiền tệ, phần trăm, đơn vị (km/h, °C, ml), số La Mã, viết tắt (TP.HCM, GS.TS, TNHH, UBND, KH&CN, v.v.), từ mượn (email, Wi-Fi, Facebook, laptop), ngoặc kép, gạch ngang, chấm phẩy, dấu ba chấm. Dùng chung cho mọi giọng ở Phase 0 tuần 3.
