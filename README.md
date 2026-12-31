# SoftKey — Bàn Phím Mềm Văn Phòng (Rust Core + TinyASR)

Bàn phím mềm đa nền tảng siêu nhẹ viết bằng **Rust**, giao diện mềm mại tao nhã thiên hướng văn phòng, hỗ trợ bộ gõ tiếng Việt chuẩn (Telex, VNI, VIQR), nhập liệu giọng nói đa ngôn ngữ bằng **TinyASR**, tùy biến sâu giao diện & hiệu ứng phím, và cam kết **tuyệt đối không lưu mật khẩu**.

## Cấu trúc dự án

- [docs/DESIGN_SPEC.md](docs/DESIGN_SPEC.md) — Tài liệu thiết kế kiến trúc tổng thể, bảo mật, UI/UX và lộ trình mở rộng Android/iOS.
- `crates/softkey-core` — Lõi thuần Rust:
  - `security.rs`: Zero-Password Guard, `InputContext`, `SecureBuffer` (tự động `zeroize` RAM), bộ lọc chặn lưu mật khẩu/token.
  - `ime.rs`: Bộ gõ tiếng Việt Telex / VNI / VIQR, bỏ dấu tự do, khôi phục từ tiếng Anh, gõ tắt (macros).
  - `spell.rs`: Sửa lỗi chính tả (Damerau-Levenshtein) & gợi ý từ nhẹ.
  - `voice.rs`: Quản lý **TinyASR** (INT4, ~44 MB khi dùng, tự giải phóng RAM khi nghỉ), danh sách **Ready Languages** & chuyển nhanh ngôn ngữ.
  - `clipboard.rs`: Gợi ý Paste nhanh (nhận diện OTP / Link / Email, tự hủy theo TTL, chặn dữ liệu nhạy cảm).
  - `theme.rs`: 5 bảng màu văn phòng tao nhã, 6 ảnh nền cơ bản tích hợp + ảnh nền tùy chọn, 5 hiệu ứng nhấn phím, tùy chỉnh kích thước phím.
- `crates/softkey-desktop` — Ứng dụng bàn phím mềm Desktop thuần Rust (`eframe`/`egui`).

## Chạy thử ngay

```bash
# Chạy toàn bộ bộ kiểm thử lõi Rust (14 unit tests)
cargo test --workspace

# Chạy bản giao diện bàn phím mềm Desktop
cargo run -p softkey-desktop
```

## Những tính năng có thể thử ngay trên bản Desktop

1. **So sánh trực tiếp ô Văn bản thường vs ô Mật khẩu (Zero-Storage):** Bấm chuyển giữa 2 ô ở trên cùng để thấy cơ chế tự động tắt gợi ý, tắt học từ, ẩn Quick-Paste và khóa Voice Input khi ở ô Mật khẩu.
2. **Gõ tiếng Việt chuẩn Laban Key:** Thử bấm `t-i-e-e-n-g-s` -> `tiếng`, `d-c` + `Space` -> `được`, hoặc bấm nút `⌨ Telex` để đổi sang `VNI / VIQR / EN`.
3. **TinyASR & Ready Languages:** Bấm `🎙 TinyASR` để nhập giọng nói, bấm `🌐 VI (3)` để chuyển nhanh giữa các ngôn ngữ trong danh sách Ready, hoặc vào **⚙ Cài đặt -> TinyASR & Ngôn ngữ** để tick thêm ngôn ngữ vào danh sách Ready.
4. **Tùy biến giao diện văn phòng:** Vào **⚙ Cài đặt -> Giao diện & Nền** hoặc **Bộ gõ & Kích thước** để đổi bảng màu, chọn màu nhấn riêng, đổi 6 ảnh nền cơ bản hoặc nạp ảnh `.png/.jpg` từ máy, chọn hiệu ứng nhấn phím (`Nhún nhẹ`, `Sóng lan tỏa`, `Viền sáng dịu`, `Phóng to phím`) và chỉnh kích thước phím.
