# Phase 5 — Sau phát hành

**Thời lượng:** liên tục · **Phụ thuộc:** [Phase 4](phase-4-release.md)

Chia thành các gói nhỏ, chọn thứ tự theo phản hồi người dùng. Mọi tính năng vẫn chạy **offline**.

| Gói | Nội dung | Ước lượng |
|---|---|---|
| **5A. Giọng tự train** | Fine-tune Piper/VITS từ dữ liệu đã thu ở Phase 3; export ONNX; đánh giá MOS so với giọng hiện có; thay giọng mặc định nếu tốt hơn | 4–6 tuần |
| **5B. Đa giọng nhân vật** | Nhận diện lời thoại theo quy tắc (dấu ngoặc kép, gạch đầu dòng, "…nói"); gán giọng theo nhân vật; dùng LLM on-device (Gemini Nano qua ML Kit GenAI) trên máy hỗ trợ | 4 tuần |
| **5C. Ngữ điệu theo ngữ cảnh** | Điều chỉnh tốc độ và độ ngắt cho đối thoại, miêu tả, đoạn kịch tính | 2–3 tuần |
| **5D. Dịch và đọc** | Dịch on-device bằng ML Kit Translation, đọc bằng giọng Việt; hiện song song bản gốc và bản dịch | 3 tuần |
| **5E. Sao lưu / chuyển máy** | Xuất/nhập tiến độ và bookmark ra file; Android Auto Backup | 1–2 tuần |
| **5F. Nguồn sách hợp pháp** | Danh mục OPDS (Project Gutenberg, Standard Ebooks) | 2 tuần |

## Chỉ số theo dõi (đo trên máy, không gửi về server nếu người dùng chưa đồng ý)
- Thời gian nghe trung bình mỗi ngày; tỉ lệ nghe hết sách.
- Điểm đánh giá trên Google Play; các lỗi phát âm người dùng báo.
