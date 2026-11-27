# ADR 0001 — Cấu trúc project và build

- **Trạng thái:** Đã chấp nhận
- **Ngày:** 2026-11-27

## Bối cảnh
Roadmap yêu cầu multi-module (`:app`, `:core:*`, `:feature:*`, `:parser:*`, `:tts:*`, `:text:normalizer-vi`) để đổi engine TTS/parser mà không đụng UI, và để test nhanh phần logic không phụ thuộc Android.

## Quyết định
- **Gradle 9.9.2, AGP 9.5.3, Kotlin 2.4.21** (Kotlin tích hợp sẵn trong AGP 9, không apply `kotlin-android`). KSP 2.3.14, Hilt 2.60.1, Compose BOM 2026.11.01.
- **compileSdk 37.2 (Compose 1.13 cần ≥ 37.1), targetSdk 36, minSdk 26** (Android 8.0 trở lên).
- **Convention plugins** trong `build-logic/` (`sachnoi.android.application`, `.library`, `.compose`, `.feature`, `sachnoi.hilt`, `sachnoi.jvm.library`). Phiên bản tập trung ở `gradle/libs.versions.toml`.
- Namespace Android tự sinh từ path module: `:parser:txt-docx-fb2` → `app.sachnoi.parser.txtdocxfb2`.
- Module **thuần JVM** (test chạy không cần emulator): `:core:model`, `:parser:api`, `:parser:epub`, `:parser:txt-docx-fb2`, `:tts:api`, `:text:normalizer-vi`.
  Module Android: phần còn lại (`:parser:pdf` vì PdfBox-Android, `:parser:mobi` vì NDK, `:tts:system`, `:tts:onnx`).
- **Lint:** ktlint (plugin `org.jlleitschuh.gradle.ktlint`, style `ktlint_official`) + Android Lint. Chưa dùng detekt vì detekt 1.23.x chưa theo kịp Kotlin 2.4; xem lại khi detekt 2.0 ổn định.
- **CI:** GitHub Actions, JDK 21: `ktlintCheck lintDebug` → `test` → `:app:assembleDebug`.
- `applicationId` tạm là `app.sachnoi`; đổi trước khi lên Google Play.

## Hệ quả
- Thêm module mới chỉ cần 3 dòng `plugins { alias(...) }`.
- Nâng phiên bản ở một chỗ duy nhất.
