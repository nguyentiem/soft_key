use egui::{Color32, Painter, Pos2, Rect, Rounding, Shape, Stroke};
use softkey_core::{BackgroundPreset, PaletteColors, Rgb};

pub fn rgb(c: Rgb, alpha: u8) -> Color32 {
    Color32::from_rgba_unmultiplied(c.0, c.1, c.2, alpha)
}

/// Draw either a built-in lightweight procedural office background or a loaded custom texture.
pub fn paint_keyboard_background(
    painter: &Painter,
    rect: Rect,
    preset: &BackgroundPreset,
    palette: &PaletteColors,
    custom_tex: Option<&egui::TextureHandle>,
    overlay_dim: f32,
) {
    let rounding = Rounding::same(14.0);
    painter.rect_filled(rect, rounding, rgb(palette.board_bg, 255));

    match preset {
        BackgroundPreset::Solid => {}
        BackgroundPreset::IvorySilk => {
            paint_soft_gradient(
                painter,
                rect,
                Color32::from_rgb(248, 245, 239),
                Color32::from_rgb(235, 230, 220),
            );
            // Subtle warm silk accent circle
            painter.circle_filled(
                Pos2::new(rect.right() - rect.width() * 0.18, rect.top() + rect.height() * 0.25),
                rect.height() * 0.65,
                Color32::from_rgba_unmultiplied(212, 198, 178, 38),
            );
        }
        BackgroundPreset::MorningMist => {
            paint_soft_gradient(
                painter,
                rect,
                Color32::from_rgb(235, 242, 249),
                Color32::from_rgb(218, 229, 242),
            );
            painter.circle_filled(
                Pos2::new(rect.left() + rect.width() * 0.2, rect.bottom()),
                rect.height() * 0.75,
                Color32::from_rgba_unmultiplied(140, 175, 212, 34),
            );
        }
        BackgroundPreset::SageLinen => {
            paint_soft_gradient(
                painter,
                rect,
                Color32::from_rgb(238, 243, 238),
                Color32::from_rgb(223, 232, 224),
            );
            // Subtle diagonal linen threads
            let stroke = Stroke::new(1.0_f32, Color32::from_rgba_unmultiplied(120, 148, 130, 22));
            let step = 18.0;
            let mut x = rect.left() - rect.height();
            while x < rect.right() {
                painter.line_segment(
                    [Pos2::new(x, rect.bottom()), Pos2::new(x + rect.height(), rect.top())],
                    stroke,
                );
                x += step;
            }
        }
        BackgroundPreset::OfficeGrid => {
            paint_soft_gradient(
                painter,
                rect,
                Color32::from_rgb(246, 246, 244),
                Color32::from_rgb(238, 239, 236),
            );
            let stroke = Stroke::new(1.0_f32, Color32::from_rgba_unmultiplied(150, 158, 168, 26));
            let step = 22.0;
            let mut x = rect.left() + step;
            while x < rect.right() {
                painter.line_segment([Pos2::new(x, rect.top()), Pos2::new(x, rect.bottom())], stroke);
                x += step;
            }
            let mut y = rect.top() + step;
            while y < rect.bottom() {
                painter.line_segment([Pos2::new(rect.left(), y), Pos2::new(rect.right(), y)], stroke);
                y += step;
            }
        }
        BackgroundPreset::TwilightHorizon => {
            paint_soft_gradient(
                painter,
                rect,
                Color32::from_rgb(33, 39, 50),
                Color32::from_rgb(47, 56, 72),
            );
            painter.circle_filled(
                Pos2::new(rect.center().x, rect.bottom() + rect.height() * 0.2),
                rect.width() * 0.45,
                Color32::from_rgba_unmultiplied(122, 162, 196, 30),
            );
        }
        BackgroundPreset::CustomImage(_) => {
            if let Some(tex) = custom_tex {
                let uv = Rect::from_min_max(Pos2::new(0.0, 0.0), Pos2::new(1.0, 1.0));
                painter.image(tex.id(), rect, uv, Color32::WHITE);
                let dim_alpha = (overlay_dim.clamp(0.0, 0.75) * 255.0) as u8;
                let dim_color = if palette.is_dark {
                    Color32::from_rgba_unmultiplied(15, 18, 24, dim_alpha)
                } else {
                    Color32::from_rgba_unmultiplied(245, 243, 238, dim_alpha)
                };
                painter.rect_filled(rect, rounding, dim_color);
            }
        }
    }

    // Refined outer border
    painter.rect_stroke(
        rect,
        rounding,
        Stroke::new(1.0_f32, rgb(palette.key_border, 180)),
    );
}

fn paint_soft_gradient(painter: &Painter, rect: Rect, top: Color32, bottom: Color32) {
    let mut mesh = egui::Mesh::default();
    let idx = mesh.vertices.len() as u32;
    mesh.colored_vertex(rect.left_top(), top);
    mesh.colored_vertex(rect.right_top(), top);
    mesh.colored_vertex(rect.right_bottom(), bottom);
    mesh.colored_vertex(rect.left_bottom(), bottom);
    mesh.add_triangle(idx, idx + 1, idx + 2);
    mesh.add_triangle(idx, idx + 2, idx + 3);
    painter.add(Shape::mesh(mesh));
}
