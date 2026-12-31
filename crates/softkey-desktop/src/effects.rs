use egui::{Align2, Color32, FontId, Painter, Rect, Rounding, Stroke, Vec2};
use softkey_core::{KeyPressEffect, PaletteColors};
use std::time::Instant;

/// Tracks active key press animations so rendering stays 60fps only during feedback,
/// and 0% CPU when idle.
#[derive(Debug, Clone)]
pub struct ActiveKeyEffect {
    pub key_id: String,
    pub label: String,
    pub rect: Rect,
    pub started_at: Instant,
}

#[derive(Debug, Default)]
pub struct EffectManager {
    active: Vec<ActiveKeyEffect>,
}

const EFFECT_DURATION_SECS: f32 = 0.22;

impl EffectManager {
    pub fn trigger(&mut self, key_id: impl Into<String>, label: impl Into<String>, rect: Rect) {
        let key_id = key_id.into();
        self.active.retain(|e| e.key_id != key_id);
        self.active.push(ActiveKeyEffect {
            key_id,
            label: label.into(),
            rect,
            started_at: Instant::now(),
        });
    }

    pub fn prune(&mut self) {
        self.active
            .retain(|e| e.started_at.elapsed().as_secs_f32() < EFFECT_DURATION_SECS);
    }

    pub fn is_animating(&self) -> bool {
        !self.active.is_empty()
    }

    /// Returns a subtle scale factor (e.g. 0.94..1.0) for SoftBounce effect.
    pub fn scale_for(&self, key_id: &str, effect: KeyPressEffect) -> f32 {
        if effect != KeyPressEffect::SoftBounce {
            return 1.0;
        }
        if let Some(ev) = self.active.iter().find(|e| e.key_id == key_id) {
            let t = (ev.started_at.elapsed().as_secs_f32() / EFFECT_DURATION_SECS).clamp(0.0, 1.0);
            // Smooth dip down to 0.93 then spring back to 1.0
            let dip = (t * std::f32::consts::PI).sin();
            1.0 - 0.07 * dip
        } else {
            1.0
        }
    }

    /// Paint overlay effects (Ripple, SubtleGlow, KeyPopup) on top of the keyboard.
    pub fn paint_overlays(
        &self,
        painter: &Painter,
        effect: KeyPressEffect,
        palette: &PaletteColors,
        radius: f32,
    ) {
        if effect == KeyPressEffect::None || effect == KeyPressEffect::SoftBounce {
            return;
        }

        let accent = palette.accent;
        for ev in &self.active {
            let t = (ev.started_at.elapsed().as_secs_f32() / EFFECT_DURATION_SECS).clamp(0.0, 1.0);
            let fade = 1.0 - t;

            match effect {
                KeyPressEffect::Ripple => {
                    let max_r = ev.rect.width().max(ev.rect.height()) * 0.65;
                    let r = 6.0 + max_r * t;
                    let alpha = (fade * 95.0) as u8;
                    painter.circle_filled(
                        ev.rect.center(),
                        r,
                        Color32::from_rgba_unmultiplied(accent.0, accent.1, accent.2, alpha),
                    );
                }
                KeyPressEffect::SubtleGlow => {
                    let alpha = (fade * 190.0) as u8;
                    let glow_rect = ev.rect.expand(2.5 * (1.0 - t * 0.4));
                    painter.rect_stroke(
                        glow_rect,
                        Rounding::same(radius + 2.0),
                        Stroke::new(
                            2.2_f32,
                            Color32::from_rgba_unmultiplied(accent.0, accent.1, accent.2, alpha),
                        ),
                    );
                }
                KeyPressEffect::KeyPopup => {
                    if ev.label.chars().count() <= 3 && !ev.label.trim().is_empty() {
                        let popup_size = Vec2::new(ev.rect.width().max(44.0) * 1.12, ev.rect.height() * 1.15);
                        let popup_center = egui::Pos2::new(
                            ev.rect.center().x,
                            ev.rect.top() - popup_size.y * 0.55,
                        );
                        let popup_rect = Rect::from_center_size(popup_center, popup_size);
                        let alpha = (fade.min(1.0) * 245.0).max(160.0) as u8;

                        painter.rect_filled(
                            popup_rect.translate(Vec2::new(0.0, 2.0)),
                            Rounding::same(10.0),
                            Color32::from_rgba_unmultiplied(0, 0, 0, 35),
                        );
                        painter.rect_filled(
                            popup_rect,
                            Rounding::same(10.0),
                            Color32::from_rgba_unmultiplied(accent.0, accent.1, accent.2, alpha),
                        );
                        painter.text(
                            popup_rect.center(),
                            Align2::CENTER_CENTER,
                            &ev.label,
                            FontId::proportional(22.0),
                            Color32::from_rgb(
                                palette.accent_text.0,
                                palette.accent_text.1,
                                palette.accent_text.2,
                            ),
                        );
                    }
                }
                _ => {}
            }
        }
    }
}
