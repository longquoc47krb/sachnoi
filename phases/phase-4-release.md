# Phase 4 — Hoàn thiện & phát hành

**Thời lượng:** 4 tuần · **Phụ thuộc:** [Phase 3](phase-3-formats-voices.md) · **Phase tiếp theo:** [Phase 5 — Sau phát hành](phase-5-post-launch.md)

## Mục tiêu
Đưa app lên Google Play với chất lượng ổn định trên nhiều loại máy.

## Công việc theo tuần

### Tuần 1 — Tích hợp hệ thống
- [ ] Android Auto qua Media3 `MediaLibraryService` (duyệt thư viện, tiếp tục nghe).
- [ ] Widget màn hình chính, Quick Settings tile.

### Tuần 2 — Trải nghiệm
- [ ] Accessibility: TalkBack, cỡ chữ lớn, độ tương phản.
- [ ] Giao diện tablet và màn hình gập; dark mode.
- [ ] Thống kê nghe (thời gian, số sách), streak.
- [ ] Onboarding: chọn và tải giọng lần đầu.

### Tuần 3 — Kiểm thử
- [ ] Test trên 10+ máy, Android 8–15; chú ý Xiaomi, Oppo, Samsung (hay kill app chạy nền).
- [ ] Màn hướng dẫn tắt tối ưu pin theo từng hãng.
- [ ] Báo lỗi crash **có opt-in** (Crashlytics hoặc ACRA); không gửi nội dung sách.
- [ ] Kiểm tra rò rỉ bộ nhớ (LeakCanary), thời gian mở app, dung lượng APK/AAB.

### Tuần 4 — Phát hành
- [ ] Trang Google Play: mô tả, ảnh chụp, video giới thiệu.
- [ ] Chính sách quyền riêng tư, mục Data Safety ("dữ liệu không rời khỏi thiết bị").
- [ ] Closed beta → Open beta → Production (rollout dần 10% → 50% → 100%).

## Tiêu chí hoàn thành
- [ ] Tỉ lệ người dùng không gặp crash ≥ 99.5%.
- [ ] Không vi phạm chính sách Google Play (foreground service, quyền truy cập file).
- [ ] App đã có trên Google Play ở trạng thái Production.
