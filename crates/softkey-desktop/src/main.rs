mod app;
mod backgrounds;
mod effects;

use app::SoftKeyApp;
use egui::{FontData, FontDefinitions, FontFamily};

fn main() -> eframe::Result<()> {
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_title("SoftKey — Bàn Phím Mềm Văn Phòng (Rust Core + TinyASR)")
            .with_inner_size([860.0, 560.0])
            .with_min_inner_size([640.0, 440.0]),
        ..Default::default()
    };

    eframe::run_native(
        "SoftKey",
        options,
        Box::new(|cc| {
            configure_vietnamese_fonts(&cc.egui_ctx);
            Ok(Box::new(SoftKeyApp::default()))
        }),
    )
}

/// Load a clean system font with full Vietnamese Unicode support (Noto Sans / DejaVu Sans).
fn configure_vietnamese_fonts(ctx: &egui::Context) {
    let candidate_paths = [
        "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
        "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
        // macOS / Windows fallbacks
        "/System/Library/Fonts/Supplemental/Arial Unicode.ttf",
        "C:\\Windows\\Fonts\\segoeui.ttf",
    ];

    let mut fonts = FontDefinitions::default();
    for path in candidate_paths {
        if let Ok(bytes) = std::fs::read(path) {
            fonts
                .font_data
                .insert("office_sans".to_owned(), FontData::from_owned(bytes).into());
            fonts
                .families
                .entry(FontFamily::Proportional)
                .or_default()
                .insert(0, "office_sans".to_owned());
            fonts
                .families
                .entry(FontFamily::Monospace)
                .or_default()
                .push("office_sans".to_owned());
            break;
        }
    }
    ctx.set_fonts(fonts);
}
