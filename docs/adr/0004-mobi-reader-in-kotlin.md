# ADR 0004 — Bộ đọc MOBI/AZW3 viết bằng Kotlin, không dùng libmobi

- **Trạng thái:** Đã chấp nhận
- **Ngày:** 2026-11-29
- **Thay cho:** kế hoạch "build libmobi bằng NDK + JNI" trong [Phase 3](../../phases/phase-3-formats-voices.md), tuần 1–2

## Bối cảnh
Kế hoạch ban đầu là biên dịch libmobi (C, LGPL-3.0) bằng Android NDK cho arm64-v8a và armeabi-v7a, rồi gọi qua JNI. Máy dev chưa có NDK. Ngoài ra, libmobi theo LGPL nên app phải cho người dùng thay được thư viện và phải kèm thông báo giấy phép.

Định dạng MOBI có tài liệu công khai (MobileRead wiki, mã của calibre và KindleUnpack). Phần cần cho một app đọc sách thành tiếng khá nhỏ: lấy text, chương, mục lục, metadata và ảnh bìa.

## Quyết định
Viết module `:parser:mobi` bằng Kotlin thuần (JVM, không có mã native):

- **Container:** đọc file PDB, các record được đọc khi cần.
- **Giải nén:** PalmDOC (LZ77) và HUFF/CDIC (port từ thuật toán của calibre). Trước khi giải nén, bỏ phần dữ liệu thừa ở đuôi mỗi record theo `extra flags`.
- **MOBI 6:** cắt chương tại `<mbp:pagebreak>` và tại các đích của mục lục. Mục lục lấy từ bảng NCX, hoặc từ các link `filepos` của trang mục lục khai báo trong `<guide>`. Đoạn nào không có chữ thì bỏ.
- **KF8 (AZW3):** dựng lại từng file HTML từ bảng skeleton và bảng fragment (bảng INDX/TAGX/CNCX). Mỗi file là một chương, giống một mục trong spine của EPUB. Với file gộp MOBI 6 + KF8, app dùng phần KF8 (đọc vị trí ranh giới từ EXTH 121).
- **Metadata:** EXTH 503 (tiêu đề), 100 (tác giả), 524 (ngôn ngữ), 201 + `first image` (ảnh bìa).
- **HTML → text:** dùng chung `HtmlText` với bộ đọc EPUB.
- **DRM:** trường `encryption` của PalmDOC khác 0 thì từ chối và báo rõ là sách có DRM, **không giải mã**. KFX và Topaz (không phải file PDB) cũng từ chối, kèm thông báo.

## Hệ quả
- Không cần NDK, không có file `.so`, không ràng buộc LGPL. Unit test chạy trên JVM.
- **Test** trên 2 file mẫu: MOBI 6 (calibre, Project Gutenberg) và AZW3 (Standard Ebooks). Đã kiểm tra số chương, mục lục khớp chương theo đúng thứ tự đọc, ảnh bìa, và việc từ chối file có cờ DRM hoặc file KFX.
- **Chưa có file mẫu** cho nén HUFF/CDIC (dùng trong sách Mobipocket cũ) và cho bảng ORDT (sách mẫu ESP). Phần HUFF/CDIC đã viết theo calibre nhưng chưa được chạy thử. Khi gặp lỗi, app báo lỗi rõ ràng chứ không crash.
- Text HTML của một cuốn (thường dưới vài MB) được giải nén một lần khi mở sách. Ảnh không được nạp.
