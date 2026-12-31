# SoftKey — Tài Liệu Thiết Kế Kiến Trúc & Đặc Tả Sản Phẩm

> **Mục tiêu:** Bàn phím mềm đa nền tảng (Desktop & Mobile) với lõi **Rust** siêu nhẹ, bộ gõ tiếng Việt chuẩn (tương đương Laban Key), nhập liệu giọng nói đa ngôn ngữ bằng **TinyASR** chạy hoàn toàn trên thiết bị, tùy biến sâu giao diện văn phòng tao nhã, và cam kết bảo mật **tuyệt đối không lưu mật khẩu**.

---

## 1. Kiến Trúc Tổng Thể (Layered Architecture)

Toàn bộ nghiệp vụ xử lý phím, bộ gõ, chính tả, gợi ý, bảo mật, clipboard và quản lý giọng nói nằm gọn trong **`softkey-core`** (thuần Rust). Tầng giao diện trên mỗi hệ điều hành chỉ làm nhiệm vụ vẽ phím, nhận sự kiện chạm/nhấn và thu âm micro.

```mermaid
flowchart TD
    subgraph UI["Tầng Giao Diện & OS Integration"]
        DT["Desktop App\n(softkey-desktop — Rust / egui)"]
        AND["Android IME\n(InputMethodService — Kotlin)"]
        IOS["iOS Keyboard Extension\n(UIInputViewController — Swift)"]
    end

    subgraph FFI["Tầng Cầu Nối (FFI)"]
        UNIFFI["softkey-ffi\n(UniFFI / C-ABI — Zero-copy structs)"]
    end

    subgraph CORE["softkey-core (Thuần Rust — Siêu nhẹ)"]
        SEC["security\nZero-Password Guard + Zeroize"]
        IME["ime\nTelex / VNI / VIQR + Gõ tắt"]
        SPELL["spell\nSpellcheck + Word Suggestion"]
        VOICE["voice\nTinyASR Engine + Ready Languages"]
        CLIP["clipboard\nQuick-Paste Bar + OTP Detector"]
        THEME["theme\nSoft Office Palettes + Presets + Effects"]
    end

    DT --> CORE
    AND --> UNIFFI --> CORE
    IOS --> UNIFFI --> CORE
    SEC -.->|Kiểm soát mọi luồng dữ liệu| IME
    SEC -.->|Chặn học từ & lịch sử| SPELL
    SEC -.->|Chặn lưu nhạy cảm| CLIP
```

### Cấu trúc Monorepo (`soft_key/`)

```text
soft_key/
├── Cargo.toml                  # Rust Workspace (resolver = "2")
├── docs/
│   └── DESIGN_SPEC.md          # Tài liệu thiết kế này
├── crates/
│   ├── softkey-core/           # Lõi thuần Rust (IME, Spell, Voice, Clipboard, Security, Theme)
│   │   ├── src/
│   │   │   ├── lib.rs
│   │   │   ├── security.rs     # InputContext, Zero-Password Guard, Zeroize buffer
│   │   │   ├── ime/            # Telex, VNI, VIQR, bỏ dấu tự do, gõ tắt
│   │   │   ├── spell.rs        # Sửa lỗi chính tả + Gợi ý từ (Trie + Edit Distance)
│   │   │   ├── voice.rs        # TinyASR adapter, Ready Languages list, Quick Switch
│   │   │   ├── clipboard.rs    # Quick-Paste items, OTP/URL detection, TTL expiry
│   │   │   ├── theme.rs        # Soft Office themes, ảnh nền cơ bản, kích thước, hiệu ứng
│   │   │   └── engine.rs       # KeyboardEngine hợp nhất mọi module
│   ├── softkey-ffi/            # (Phase 3) UniFFI / C-ABI bindings cho Android & iOS
│   └── softkey-desktop/        # Ứng dụng bàn phím mềm Desktop thuần Rust (eframe/egui)
│       └── src/
│           ├── main.rs         # Khởi tạo cửa sổ, nạp font tiếng Việt (Noto Sans)
│           ├── app.rs          # Giao diện bàn phím, thanh gợi ý, bảng cài đặt
│           ├── effects.rs      # Hiệu ứng nhấn phím (Bounce, Ripple, Glow, Key Popup)
│           └── backgrounds.rs  # Ảnh nền cơ bản tích hợp + tải ảnh nền từ máy
```

---

## 2. Đặc Tả Các Module Cốt Lõi (`softkey-core`)

### 2.1. Bảo Mật & Quyền Riêng Tư (`security.rs`) — Nguyên Tắc Bất Khả Xâm Phạm
**Cam kết cốt lõi:** *Tuyệt đối không lưu mật khẩu người dùng nhập, xử lý 100% cục bộ (offline-first).*

| Ngữ cảnh nhập liệu (`InputContext`) | Bộ gõ Tiếng Việt | Học từ mới | Sửa chính tả & Gợi ý | Lưu Clipboard | Bộ đệm (Buffer) |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **`Normal`** (Văn bản thường) | Bật | Tùy chọn | Bật | Bật (có TTL) | Xóa khi commit |
| **`Password`** (Ô mật khẩu) | **Tắt bắt buộc** | **Khóa cứng** | **Tắt bắt buộc** | **Khóa cứng** | **Zeroize ngay lập tức** sau từng phím |
| **`Sensitive`** (OTP, thẻ, PIN) | Tắt | **Khóa cứng** | Tắt | **Khóa cứng** | **Zeroize** khi đổi focus |
| **`Incognito`** (Chế độ ẩn danh) | Bật | **Khóa cứng** | Chỉ dùng từ điển gốc | **Khóa cứng** | **Zeroize** khi kết thúc |

**Cơ chế kỹ thuật bảo vệ:**
1. **OS-Level Field Detection:**
   - Android: Kiểm tra `EditorInfo.inputType` (`TYPE_TEXT_VARIATION_PASSWORD`, `TYPE_TEXT_VARIATION_WEB_PASSWORD`, `TYPE_TEXT_VARIATION_VISIBLE_PASSWORD`, `TYPE_NUMBER_VARIATION_PASSWORD`).
   - iOS: Kiểm tra `textDocumentProxy.isSecureTextEntry == true`.
   - Desktop: Tự động chuyển `InputContext::Password` khi phát hiện ô bảo mật từ OS IME / Accessibility hoặc nút khóa nhanh **Privacy Shield** trên thanh công cụ.
2. **Memory Zeroization:** Mọi bộ đệm tạm (`composing_buffer`) đều sử dụng crate `zeroize` để ghi đè `0x00` vào RAM ngay khi rời khỏi ô mật khẩu hoặc commit phím, ngăn đọc trộm bộ nhớ.
3. **Zero Telemetry:** Không có quyền truy cập mạng cho lõi gõ phím (`softkey-core`). Mạng chỉ được kích hoạt tường minh tại tầng tải gói ngôn ngữ TinyASR khi người dùng bấm tải.

---

### 2.2. Bộ Gõ Tiếng Việt Chuẩn (`ime/`) — Tương Đương Laban Key
- **Kiểu gõ hỗ trợ:** `Telex`, `VNI`, `VIQR`, `Plain (EN)`.
- **Bỏ dấu tự do:** Cho phép gõ dấu thanh (`s, f, r, x, j` hoặc `1..5`) ở bất kỳ vị trí nào trong âm tiết, tự động đặt dấu đúng vị trí theo quy tắc chính tả mới (`hòa`, `thúy`, `tiếng`, `người`).
- **Khôi phục từ gốc (Double-key escape):** Gõ lặp phím dấu (ví dụ `ass` -> `as`, `dd` -> `đ`, `ddd` -> `dd`) để nhập từ tiếng Anh tự nhiên mà không cần chuyển bàn phím.
- **Gõ tắt (Text Expansion / Macros):** Ví dụ `k` -> `không`, `dc` -> `được`, `@mail` -> email công việc; có thể bật/tắt hoặc thêm sửa xóa.

---

### 2.3. Sửa Lỗi Chính Tả & Gợi Ý Từ (`spell.rs`)
- **Thiết kế siêu nhẹ (< 2 MB RAM):**
  - Danh sách từ điển cốt lõi tiếng Việt + tiếng Anh văn phòng lưu dạng mảng nén nhỏ gọn.
  - Gợi ý tiền tố (Prefix Completion) theo tần suất sử dụng.
  - Sửa lỗi chính tả (Autocorrect) dựa trên khoảng cách **Damerau-Levenshtein** (bắt lỗi gõ nhầm phím liền kề trên QWERTY và lỗi đảo ký tự, ví dụ `teh` -> `the`, `ngyuen` -> `nguyễn`, `côgn` -> `công`).
- **Không bao giờ học từ trong ngữ cảnh `Password` / `Sensitive` / `Incognito`.**

---

### 2.4. Voice Input Với TinyASR (`voice.rs`)
Tận dụng thư viện **TinyASR** (`dkaraush/tinyasr` — thuần Rust, trọng số lượng tử hóa INT4, không cần GPU, hỗ trợ 75 ngôn ngữ):
- **Đặc tính bộ nhớ cực thấp:**
  - Gói mô hình chỉ ~30–38 MiB/nhóm ngôn ngữ.
  - RAM khi hoạt động: ~40–46 MB (INT4 trực tiếp trên RAM).
  - **Lazy Load & Idle Unload:** Chỉ nạp mô hình vào RAM khi người dùng bấm nút Micro; tự động giải phóng (`drop`) sau `60 giây` không dùng để đưa RAM của bàn phím về mức ~5–20 MB.
- **Danh sách Ready Languages (Ngôn ngữ sẵn sàng):**
  - Người dùng chọn sẵn danh sách ngôn ngữ hay dùng (ví dụ: `Tiếng Việt (vi)`, `English (en)`, `日本語 (ja)`, `한국어 (ko)`, `中文 (zh)`, `Français (fr)`).
  - Hiển thị trạng thái từng gói: `Ready (Offline)` / `Not Downloaded`.
- **Quick Language Switcher:**
  - Nút chuyển nhanh ngay cạnh phím Micro hoặc vuốt phím `Space` để xoay vòng tức thì trong danh sách **Ready Languages**.
  - Hỗ trợ chế độ `Auto-Detect` (kết hợp `tinylid` ~4 MiB) và chế độ `Streaming + Silero VAD` tự động ngắt câu, tự viết hoa và thêm dấu câu.

---

### 2.5. Gợi Ý Paste Nhanh (`clipboard.rs`)
- Lưu tối đa 10 mục gần nhất trong RAM (không ghi xuống ổ đĩa đối với mục nhạy cảm).
- **Nhận diện thông minh:** Tự động gắn nhãn `OTP`, `Link`, `Email`, `Text` và hiển thị dưới dạng **Quick-Paste Pill** trên thanh gợi ý trong 60 giây sau khi copy.
- **An toàn:** Tự động bỏ qua dữ liệu bị đánh dấu `IS_SENSITIVE` từ OS clipboard hoặc chuỗi có cấu trúc mật khẩu/khóa bí mật.

---

## 3. Thiết Kế Giao Diện Văn Phòng Tao Nhã (`theme.rs`)

### 3.1. Bảng Màu Chủ Đạo (Soft Office Palettes)
Hướng tới cảm giác êm mắt khi làm việc nhiều giờ, độ tương phản đạt chuẩn WCAG AA, bo góc mềm mại (`8px–12px`), không chói gắt:

| Chủ đề | Nền bàn phím | Nền phím thường | Nền phím chức năng | Màu nhấn (Accent) | Màu chữ |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **Ivory Paper** (Mặc định) | `#F4F2ED` | `#FFFFFF` | `#E6E2D8` | `#4A6B82` (Slate Blue) | `#2C3036` |
| **Morning Slate** | `#EAEFF5` | `#F9FBFD` | `#D7E0EB` | `#3B5E8C` (Steel Blue) | `#1F2A37` |
| **Sage Mist** | `#EEF2EE` | `#FAFBF9` | `#DCE4DC` | `#4E7461` (Office Sage) | `#24312A` |
| **Warm Sand** | `#F5EFE6` | `#FFFDF9` | `#E8DDD0` | `#8C6A4A` (Warm Taupe) | `#332B24` |
| **Twilight Ink** (Tối dịu) | `#1E2229` | `#2A303B` | `#232832` | `#7AA2C4` (Soft Sky) | `#E5E9F0` |

### 3.2. Tùy Biến Người Dùng
1. **Hiệu ứng khi ấn phím (`KeyPressEffect`):**
   - `SoftBounce`: Phím nhún nhẹ (scale 0.94 -> 1.0) mượt mà.
   - `Ripple`: Sóng lan tỏa dịu nhẹ từ tâm phím bằng màu Accent bán trong suốt.
   - `SubtleGlow`: Viền sáng mảnh tỏa quanh phím vừa bấm.
   - `KeyPopup`: Bong bóng phóng to ký tự phía trên phím (rất hữu ích cho màn hình cảm ứng).
   - `None`: Tắt hiệu ứng để tiết kiệm pin tối đa.
2. **Kích thước phím (`KeySizePreset` + thanh trượt):**
   - Preset: `Compact` (Gọn), `Comfort` (Văn phòng — mặc định), `Spacious` (Rộng dễ bấm).
   - Tùy chỉnh chi tiết: chiều cao phím (`38px–62px`), khoảng cách giữa các phím (`3px–10px`), độ bo góc (`4px–16px`), độ trong suốt phím (`40%–100%`) khi dùng ảnh nền.
3. **Ảnh nền phím (`BackgroundPreset` + Ảnh tùy chọn):**
   - **6 ảnh nền cơ bản tích hợp sẵn** (render procedural siêu nhẹ, không tốn dung lượng gói cài):
     1. *Màu đơn sắc (Solid Theme)*
     2. *Lụa Ngà Văn Phòng (Ivory Silk Gradient)*
     3. *Sương Sớm Bầu Trời (Morning Mist Gradient)*
     4. *Lá Xô Thơm Nhẹ (Sage Linen Texture)*
     5. *Giấy Kẻ Ô Mờ (Minimal Office Grid)*
     6. *Chiều Tối Tĩnh Lặng (Twilight Horizon)*
   - **Ảnh nền từ máy người dùng:** Chọn file `.png` / `.jpg` bất kỳ, hỗ trợ điều chỉnh độ mờ/lớp phủ (Overlay Dim) để chữ trên phím luôn rõ ràng.

---

## 4. Ngân Sách Tài Nguyên & Hiệu Năng

| Chỉ số | Mục tiêu | Cách đạt được |
| :--- | :--- | :--- |
| **RAM lõi `softkey-core`** | `< 5 MB` | Cấu trúc dữ liệu tĩnh/compact, không GC, zero-allocation trên hot path gõ phím |
| **RAM Desktop App (idle)** | `< 25 MB` | Thuần Rust (`egui`/`eframe`), không nhúng Chromium/Electron |
| **RAM khi bật Voice (TinyASR)** | `+45 MB` (tạm thời) | INT4 quantized model, tự động `drop()` sau khi idle |
| **Độ trễ xử lý 1 phím** | `< 0.5 ms` | Xử lý đồng bộ O(1)/O(k) trong Rust |
| **Độ trễ chuyển ngôn ngữ Ready** | `< 50 ms` | Danh sách ngôn ngữ sẵn sàng cache metadata + chuyển ngữ cảnh ngay |

---

## 5. Lộ Trình Triển Khai (Roadmap)

- **Phase 1 (Triển khai ngay trong workspace này):**
  - Hoàn thiện `softkey-core`: Bộ gõ Tiếng Việt (Telex/VNI/VIQR + gõ tắt), Spellcheck & Gợi ý từ, Quick-Paste Clipboard, Zero-Password Security Guard, Hệ thống Theme/Background/Effects/Sizing, và Module Voice Ready-Languages + TinyASR engine interface.
  - Hoàn thiện `softkey-desktop`: Ứng dụng bàn phím mềm Desktop thuần Rust đầy đủ giao diện văn phòng tao nhã, bảng cài đặt trực quan, hiệu ứng nhấn phím mượt, chuyển ngôn ngữ giọng nói nhanh, kiểm thử chế độ mật khẩu.
- **Phase 2 (Tích hợp TinyASR Audio Pipeline thực tế):**
  - Kết nối thu âm micro đa nền tảng (`cpal`) + nạp mô hình `TelegramMessenger/TinyASR` (INT4) trực tiếp từ thư mục cục bộ hoặc trình tải gói ngôn ngữ.
- **Phase 3 (Android IME — Thay thế Laban Key):**
  - Xây dựng `softkey-ffi` (UniFFI) + dự án Android `InputMethodService` (Kotlin + Jetpack Compose / Custom View), đọc trực tiếp `EditorInfo.inputType` để kích hoạt Zero-Password Guard.
- **Phase 4 (Desktop System-Wide IME & iOS):**
  - Tích hợp IBus/Fcitx5 (Linux), TSF (Windows), InputMethodKit (macOS), và iOS `UIInputViewController`.
