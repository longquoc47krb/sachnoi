# TTS Offline cho tiếng Việt trên Android

> Mục tiêu: đọc sách bằng giọng tự nhiên, **không cần mạng**, chạy mượt trên máy tầm trung (RAM 4 GB, chip loại Snapdragon 6xx hoặc Helio G9x).
>
> Các con số về kích thước, tốc độ và license dưới đây là **ước lượng tham khảo**. Phải đo lại và kiểm tra lại ở Phase 0.

---

## 1. Các lựa chọn engine

| Engine | Chất lượng giọng Việt | Kích thước | Tốc độ trên máy | License | Kết luận |
|---|---|---|---|---|---|
| **Android TextToSpeech** (gói giọng Việt offline của Google) | Khá, hơi "máy" | 0 (đã có trên máy) | Rất nhanh | Miễn phí cho app dùng | **Fallback** cho máy yếu |
| **Piper (VITS) qua sherpa-onnx**: `vi_VN-vais1000-medium`, `vi_VN-25hours_single-low`, `vi_VN-vivos-x_low` | Khá đến tốt, tuỳ model | 20–65 MB/giọng | Nhanh hơn thời gian thực (RTF ~0.1–0.4) | Theo dataset gốc, **phải kiểm tra từng model** | **Engine chính** |
| **Meta MMS-TTS** (`vie`) | Trung bình | ~100 MB | Được | **CC-BY-NC**, cấm thương mại | Chỉ dùng thử nghiệm |
| **VITS/Matcha tự train** trên dữ liệu có bản quyền | Tốt nhất có thể đạt được | 30–80 MB | Nhanh | Của mình | **Mục tiêu dài hạn** |
| F5-TTS-Vietnamese, VietTTS (CosyVoice), XTTS | Rất tự nhiên | 300 MB – vài GB | Quá chậm trên điện thoại, cần GPU | Phức tạp | Không phù hợp on-device |

**Chiến lược 3 tầng:**
1. **Mặc định:** Piper qua sherpa-onnx (giọng nam và giọng nữ).
2. **Fallback:** Android TTS, dùng khi máy yếu, máy quá nóng hoặc người dùng chưa tải giọng.
3. **Dài hạn:** tự fine-tune giọng riêng (VITS/Piper) để có chất lượng tốt và license sạch.

---

## 2. Kiến trúc engine

```kotlin
interface TtsEngine {
    val id: String
    suspend fun init(voice: Voice)
    /** Trả PCM float [-1, 1] cho 1 câu. Phải hỗ trợ huỷ (cancellable). */
    suspend fun synthesize(text: String, speed: Float): PcmAudio
    fun release()
}

data class PcmAudio(val samples: FloatArray, val sampleRate: Int)
```

### Pipeline phát (producer / consumer)

```
 Danh sách câu ──► [Synth worker] ──Channel(capacity=4)──► [Audio writer: AudioTrack] ──► loa
   (từ câu i)       (Dispatchers.Default,                  (phát tuần tự, báo
                     1 thread riêng)                        "đang đọc câu k" → UI highlight)
```

- **Prefetch 3–5 câu.** Channel đầy thì worker tạm dừng, đỡ tốn pin.
- **Seek, đổi giọng, đổi tốc độ:** huỷ job, xoá channel, bắt đầu lại từ câu mới.
- **Highlight theo câu** là việc đơn giản vì mỗi chunk audio ứng đúng với 1 câu.
- **Cache:** lưu PCM đã encode (Opus/AAC) theo khoá `hash(text|voiceId|speed)`. Phát lại một đoạn đã nghe thì không phải tổng hợp lại.
- **Tích hợp Media3:** cách đơn giản nhất là tự viết một `SimpleBasePlayer` bọc AudioTrack, để vẫn có MediaSession, notification và nút điều khiển trên tai nghe. Cách khác là ghi chunk ra file rồi cho ExoPlayer phát playlist; cách này dễ hơn nhưng độ trễ cao hơn.

---

## 3. Tích hợp sherpa-onnx (Piper)

**Phụ thuộc:** AAR sherpa-onnx (lấy từ GitHub Releases của k2-fsa/sherpa-onnx), gồm `.so` cho `arm64-v8a` và `armeabi-v7a`.

**Một giọng Piper gồm:**
- `vi_VN-xxx.onnx` (model)
- `tokens.txt`
- thư mục `espeak-ng-data/` (phonemizer). Thư mục này **phải nằm trên filesystem**, không đọc trực tiếp từ assets. Lần đầu chạy cần copy từ assets sang `filesDir`.

```kotlin
class SherpaPiperEngine(private val voiceDir: File) : TtsEngine {
    private lateinit var tts: OfflineTts

    override suspend fun init(voice: Voice) = withContext(Dispatchers.IO) {
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = File(voiceDir, voice.modelFile).absolutePath,
                    tokens = File(voiceDir, "tokens.txt").absolutePath,
                    dataDir = File(voiceDir, "espeak-ng-data").absolutePath,
                ),
                numThreads = 2,      // 2–4; nhiều thread hơn = nhanh hơn nhưng nóng máy hơn
                provider = "cpu",
            ),
        )
        tts = OfflineTts(config = config)
    }

    override suspend fun synthesize(text: String, speed: Float): PcmAudio =
        withContext(Dispatchers.Default) {
            val a = tts.generate(text = text, sid = 0, speed = speed)
            PcmAudio(a.samples, a.sampleRate)
        }

    override fun release() = tts.release()
}
```

**Lưu ý:**
- Load model mất 0.5–2 giây, nên làm một lần rồi giữ instance. Gọi `release()` khi đổi giọng.
- Câu quá dài (hơn khoảng 300 ký tự) sẽ chậm và dễ đọc sai ngữ điệu. Nên cắt thêm ở dấu phẩy hoặc chấm phẩy.
- Câu đầu tiên có độ trễ khi bấm play. Có thể tổng hợp câu đầu ngay lúc mở sách để bù.
- Dùng `speed` của engine (thay đổi length_scale) cho tự nhiên hơn so với tăng tốc audio. Khi cần trên 2x thì kết hợp thêm time-stretch (Sonic, có sẵn trong ExoPlayer).

### Fallback: Android TextToSpeech
- Dùng `synthesizeToFile()` để lấy audio và cache, hoặc `speak()` kết hợp `UtteranceProgressListener` để biết câu nào đang đọc.
- Kiểm tra `tts.voices` xem có giọng `vi-VN` với `isNetworkConnectionRequired == false` không. Nếu chưa có, hướng dẫn người dùng tải gói giọng Việt trong Cài đặt.

---

## 4. Chuẩn hoá văn bản tiếng Việt

Model offline nhỏ **không tự hiểu** số, ký hiệu hay viết tắt. Thiếu bước này thì giọng sẽ đọc sai hoặc bỏ qua. Viết thành module riêng `:text:normalizer-vi`, có bộ test lớn.

| Đầu vào | Đầu ra |
|---|---|
| `1.250.000 đ` | một triệu hai trăm năm mươi nghìn đồng |
| `Chương XIV` | chương mười bốn |
| `27/11/2026` | ngày hai mươi bảy tháng mười một năm hai nghìn không trăm hai mươi sáu |
| `20h30` | hai mươi giờ ba mươi phút |
| `3,5 kg`, `45%`, `37°C` | ba phẩy năm ki-lô-gam, bốn mươi lăm phần trăm, ba mươi bảy độ xê |
| `TP.HCM`, `GS.TS`, `v.v.` | thành phố Hồ Chí Minh, giáo sư tiến sĩ, vân vân |
| `email`, `Facebook` | i-meo, phây-búc (theo từ điển phiên âm) |
| `"…"`, `—`, `;` | chèn khoảng lặng: 150–400 ms tuỳ loại dấu |

Ngoài ra:
- Chuẩn hoá Unicode về NFC. Text từ PDF hay dùng dấu tổ hợp (NFD) làm model phát âm sai.
- Thống nhất kiểu đặt dấu thanh (`hoà` / `hòa`) theo cách model được train.
- Cho người dùng **tự thêm từ điển phát âm** (thay A bằng B).

---

## 5. Hiệu năng & pin

| Kỹ thuật | Tác dụng |
|---|---|
| Lượng tử hoá model sang **int8** | Model nhỏ hơn khoảng 2–4 lần, nhanh hơn, chất lượng giảm ít |
| Chọn model theo máy: RAM ≤ 3 GB dùng bản `low`/`x_low`, máy mạnh dùng `medium` | Đọc mượt trên mọi máy |
| Đo RTF lúc runtime. Nếu RTF > 0.8 thì tự giảm chất lượng hoặc chuyển sang Android TTS | Không bị ngắt quãng |
| Render trước cả chương khi đang sạc (WorkManager, `requiresCharging`) | Lúc nghe gần như không tốn CPU |
| Theo dõi `PowerManager.thermalStatus`; khi máy nóng thì giảm số thread | Tránh quá nhiệt |

**Mục tiêu đo ở Phase 0:** RTF < 0.3, câu đầu phát trong < 1 giây, RAM < 250 MB, pin tiêu hao < 8%/giờ khi tắt màn hình.

---

## 6. Tự train giọng riêng (dài hạn)

1. **Dữ liệu:** 10–30 giờ thu âm **một người đọc**, phòng yên tĩnh, có bản quyền rõ ràng. Có thể thuê người đọc và ký hợp đồng chuyển nhượng quyền giọng nói. Các dataset công khai (InfoRe, VIVOS, VAIS-1000…) **phải kiểm tra license** trước khi dùng thương mại; VIVOS là CC BY-NC-SA, cấm thương mại.
2. **Train:** fine-tune từ checkpoint Piper có sẵn bằng `piper_train` (1 GPU 24 GB, khoảng 1–3 ngày), hoặc train Matcha-TTS cùng vocoder.
3. **Export ONNX**, rồi chạy luôn với sherpa-onnx, không phải đổi code app.
4. **Đánh giá:** MOS với 20+ người nghe, đặt cạnh giọng Piper hiện có và Android TTS.

---

## 7. Checklist Phase 0 cho phần offline

- [ ] App demo: ô nhập text, chọn engine, nút phát, hiển thị RTF và độ trễ.
- [ ] Tải 3 model Piper `vi_VN` và gói giọng Việt của Android TTS; đọc cùng 1 đoạn văn mẫu khoảng 500 từ (có số, ngày, viết tắt).
- [ ] Đo trên 3 máy: yếu, tầm trung, mạnh.
- [ ] Đánh giá tai nghe: 5 người chấm điểm 1–5.
- [ ] Lập bảng license cho từng model.
- [ ] Chốt giọng mặc định và mức cấu hình tối thiểu cho mỗi model.
