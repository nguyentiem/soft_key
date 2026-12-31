use crate::backgrounds::{paint_keyboard_background, rgb};
use crate::effects::EffectManager;
use egui::{
    Align2, Color32, FontId, Frame, Margin, RichText, Rounding, Sense, Stroke, TextureHandle,
    TextureOptions, Ui, Vec2,
};
use softkey_core::{
    BackgroundPreset, EngineOutput, InputContext, InputMethod, KeyPressEffect, KeySizePreset,
    KeyboardEngine, OfficePalette, Rgb, SuggestionKind, VoiceState,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ActiveField {
    NormalDoc,
    PasswordField,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum SettingsTab {
    Appearance,
    Typing,
    Voice,
    Security,
}

pub struct SoftKeyApp {
    engine: KeyboardEngine,
    effects: EffectManager,
    normal_text: String,
    password_text: String,
    active_field: ActiveField,
    incognito_toggle: bool,
    symbols_layer: bool,
    show_settings: bool,
    settings_tab: SettingsTab,
    custom_bg_path_input: String,
    custom_bg_texture: Option<TextureHandle>,
    custom_bg_error: Option<String>,
    status_toast: Option<String>,
}

impl Default for SoftKeyApp {
    fn default() -> Self {
        let mut engine = KeyboardEngine::default();
        // Seed one harmless office clip so user can immediately see the Quick-Paste pill
        engine
            .clipboard
            .push("482910", false, InputContext::Normal);
        Self {
            engine,
            effects: EffectManager::default(),
            normal_text: String::from("Xin chào! Thử gõ tiếng Việt (Telex/VNI) hoặc bấm Micro TinyASR."),
            password_text: String::new(),
            active_field: ActiveField::NormalDoc,
            incognito_toggle: false,
            symbols_layer: false,
            show_settings: false,
            settings_tab: SettingsTab::Appearance,
            custom_bg_path_input: String::new(),
            custom_bg_texture: None,
            custom_bg_error: None,
            status_toast: None,
        }
    }
}

impl SoftKeyApp {
    fn effective_context(&self) -> InputContext {
        if self.active_field == ActiveField::PasswordField {
            InputContext::Password
        } else if self.incognito_toggle {
            InputContext::Incognito
        } else {
            InputContext::Normal
        }
    }

    fn sync_context(&mut self) {
        let target = self.effective_context();
        if self.engine.context != target {
            self.engine.set_input_context(target);
        }
    }

    fn apply_output(&mut self, out: EngineOutput) {
        let buf = match self.active_field {
            ActiveField::NormalDoc => &mut self.normal_text,
            ActiveField::PasswordField => &mut self.password_text,
        };
        match out {
            EngineOutput::ComposingUpdated => {}
            EngineOutput::Commit(text) => buf.push_str(&text),
            EngineOutput::DeleteBackward => {
                buf.pop();
            }
            EngineOutput::Enter => buf.push('\n'),
        }
    }

    fn load_custom_background(&mut self, ctx: &egui::Context, path: &str) {
        let trimmed = path.trim();
        if trimmed.is_empty() {
            self.custom_bg_error = Some("Vui lòng nhập đường dẫn file ảnh (.png / .jpg).".into());
            return;
        }
        match image::open(trimmed) {
            Ok(img) => {
                let rgba = img.to_rgba8();
                let size = [rgba.width() as usize, rgba.height() as usize];
                let color_image = egui::ColorImage::from_rgba_unmultiplied(size, rgba.as_raw());
                let tex = ctx.load_texture("custom_kb_bg", color_image, TextureOptions::LINEAR);
                self.custom_bg_texture = Some(tex);
                self.engine.config.background = BackgroundPreset::CustomImage(trimmed.to_string());
                self.custom_bg_error = None;
                self.status_toast = Some("Đã áp dụng ảnh nền tùy chọn.".into());
            }
            Err(err) => {
                self.custom_bg_error = Some(format!("Không thể mở ảnh: {err}"));
            }
        }
    }

    fn render_demo_header(&mut self, ui: &mut Ui) {
        let pal = self.engine.config.resolved_colors();
        let accent = rgb(pal.accent, 255);
        let text_primary = rgb(pal.text_primary, 255);
        let text_secondary = rgb(pal.text_secondary, 255);

        ui.horizontal(|ui| {
            ui.label(
                RichText::new("SoftKey")
                    .size(19.0)
                    .strong()
                    .color(text_primary),
            );
            ui.label(
                RichText::new("Rust Core · Soft Office · TinyASR")
                    .size(12.0)
                    .color(text_secondary),
            );

            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                let settings_label = if self.show_settings {
                    "Đóng cài đặt"
                } else {
                    "⚙ Cài đặt"
                };
                if ui.button(settings_label).clicked() {
                    self.show_settings = !self.show_settings;
                }

                // Incognito switch
                if ui
                    .selectable_label(self.incognito_toggle, "🛡 Ẩn danh")
                    .clicked()
                {
                    self.incognito_toggle = !self.incognito_toggle;
                    self.sync_context();
                }

                // Security status pill
                let ctx_badge = self.engine.context.display_badge();
                let badge_bg = if self.engine.context.is_password() {
                    Color32::from_rgb(176, 68, 68)
                } else if self.engine.context.is_zero_storage() {
                    Color32::from_rgb(120, 96, 152)
                } else {
                    accent
                };
                Frame::none()
                    .fill(badge_bg)
                    .rounding(Rounding::same(10.0))
                    .inner_margin(Margin::symmetric(8.0, 3.0))
                    .show(ui, |ui| {
                        ui.label(RichText::new(ctx_badge).size(11.5).color(Color32::WHITE));
                    });
            });
        });

        ui.add_space(6.0);

        // Dual test fields: Normal Office Document vs Password Field
        ui.columns(2, |cols| {
            // Left: Normal document field
            let is_normal = self.active_field == ActiveField::NormalDoc;
            Frame::none()
                .fill(rgb(pal.key_bg, 255))
                .stroke(Stroke::new(
                    if is_normal { 1.8_f32 } else { 1.0_f32 },
                    if is_normal { accent } else { rgb(pal.key_border, 255) },
                ))
                .rounding(Rounding::same(10.0))
                .inner_margin(Margin::same(10.0))
                .show(&mut cols[0], |ui| {
                    ui.horizontal(|ui| {
                        if ui
                            .selectable_label(is_normal, "📝 Văn bản thường (Normal)")
                            .clicked()
                        {
                            self.active_field = ActiveField::NormalDoc;
                            self.sync_context();
                        }
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            if ui.small_button("Xóa").clicked() {
                                self.normal_text.clear();
                                self.engine.set_input_context(self.effective_context());
                            }
                        });
                    });
                    ui.add_space(4.0);
                    let composing = if is_normal {
                        self.engine.composing_text()
                    } else {
                        ""
                    };
                    let display = if composing.is_empty() {
                        format!("{}|", self.normal_text)
                    } else {
                        format!("{}[{}]|", self.normal_text, composing)
                    };
                    ui.label(RichText::new(display).size(14.0).color(text_primary));
                });

            // Right: Password field (Zero-Storage Guarantee)
            let is_pass = self.active_field == ActiveField::PasswordField;
            Frame::none()
                .fill(rgb(pal.key_bg, 255))
                .stroke(Stroke::new(
                    if is_pass { 1.8_f32 } else { 1.0_f32 },
                    if is_pass {
                        Color32::from_rgb(176, 68, 68)
                    } else {
                        rgb(pal.key_border, 255)
                    },
                ))
                .rounding(Rounding::same(10.0))
                .inner_margin(Margin::same(10.0))
                .show(&mut cols[1], |ui| {
                    ui.horizontal(|ui| {
                        if ui
                            .selectable_label(is_pass, "🔒 Ô Mật Khẩu (Zero-Storage)")
                            .clicked()
                        {
                            self.active_field = ActiveField::PasswordField;
                            self.sync_context();
                        }
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            if ui.small_button("Xóa").clicked() {
                                self.password_text.clear();
                            }
                        });
                    });
                    ui.add_space(4.0);
                    let masked: String = "•".repeat(self.password_text.chars().count());
                    let display = if masked.is_empty() {
                        "Bấm vào đây để thử gõ mật khẩu (không lưu, không học từ)".to_string()
                    } else {
                        format!("{masked}|  ({} ký tự)", self.password_text.chars().count())
                    };
                    ui.label(
                        RichText::new(display)
                            .size(13.5)
                            .color(if masked.is_empty() {
                                text_secondary
                            } else {
                                text_primary
                            }),
                    );
                });
        });

        if let Some(toast) = &self.status_toast {
            ui.add_space(4.0);
            ui.label(RichText::new(toast).size(11.5).color(accent));
        }
    }

    fn render_toolbar(&mut self, ui: &mut Ui) {
        let pal = self.engine.config.resolved_colors();
        let accent = rgb(pal.accent, 255);
        let text_primary = rgb(pal.text_primary, 255);
        let text_secondary = rgb(pal.text_secondary, 255);

        Frame::none()
            .fill(rgb(pal.toolbar_bg, 245))
            .rounding(Rounding::same(10.0))
            .inner_margin(Margin::symmetric(10.0, 6.0))
            .show(ui, |ui| {
                ui.horizontal_wrapped(|ui| {
                    // 1. Voice input button (TinyASR)
                    let is_listening = matches!(self.engine.voice.state, VoiceState::Listening { .. });
                    let mic_text = if is_listening {
                        "⏹ Dừng & Chèn"
                    } else {
                        "🎙 TinyASR"
                    };
                    let mic_btn = egui::Button::new(
                        RichText::new(mic_text)
                            .size(12.5)
                            .color(if is_listening {
                                Color32::WHITE
                            } else {
                                rgb(pal.accent_text, 255)
                            }),
                    )
                    .fill(if is_listening {
                        Color32::from_rgb(192, 72, 72)
                    } else {
                        accent
                    })
                    .rounding(Rounding::same(8.0));

                    if ui.add(mic_btn).clicked() {
                        if is_listening {
                            if let Some(text) = self.engine.voice.stop_and_commit() {
                                self.apply_output(EngineOutput::Commit(format!("{text} ")));
                                self.status_toast = Some(format!(
                                    "TinyASR ({}) đã nhận diện và chèn văn bản.",
                                    self.engine.voice.active_lang.to_uppercase()
                                ));
                            }
                        } else {
                            match self.engine.voice.start_listening(self.engine.context) {
                                Ok(()) => {
                                    self.status_toast = Some(format!(
                                        "TinyASR đang nghe [{}] · RAM mô hình: {:.0} MB",
                                        self.engine.voice.active_lang.to_uppercase(),
                                        self.engine.voice.estimated_ram_mb()
                                    ));
                                }
                                Err(msg) => {
                                    self.status_toast = Some(msg.to_string());
                                }
                            }
                        }
                    }

                    // 2. Quick Ready-Language Switcher Pill
                    let active_code = self.engine.voice.active_lang.to_uppercase();
                    let ready_count = self.engine.voice.ready_languages().len();
                    let lang_btn = egui::Button::new(
                        RichText::new(format!("🌐 {active_code} ({ready_count})"))
                            .size(12.0)
                            .color(text_primary),
                    )
                    .fill(rgb(pal.key_bg, 235))
                    .rounding(Rounding::same(8.0));
                    if ui
                        .add(lang_btn)
                        .on_hover_text("Bấm để chuyển nhanh giữa các ngôn ngữ trong danh sách Ready")
                        .clicked()
                    {
                        let next = self.engine.voice.switch_next_ready();
                        self.status_toast =
                            Some(format!("Đã chuyển nhanh ngôn ngữ Voice -> {}", next.to_uppercase()));
                    }

                    // 3. IME method switcher (Telex / VNI / VIQR / EN)
                    let ime_btn = egui::Button::new(
                        RichText::new(format!("⌨ {}", self.engine.config.input_method.label()))
                            .size(12.0)
                            .color(text_primary),
                    )
                    .fill(rgb(pal.key_bg, 235))
                    .rounding(Rounding::same(8.0));
                    if ui.add(ime_btn).clicked() {
                        let next = self.engine.cycle_input_method();
                        self.status_toast = Some(format!("Kiểu gõ: {}", next.label()));
                    }

                    ui.separator();

                    // 4. Live Voice Partial Banner OR Word Suggestions + Quick-Paste Pill
                    if let VoiceState::Listening { partial_text, .. } = &self.engine.voice.state {
                        ui.label(
                            RichText::new(partial_text)
                                .size(12.5)
                                .italics()
                                .color(Color32::from_rgb(192, 72, 72)),
                        );
                    } else if self.engine.context.is_password() {
                        ui.label(
                            RichText::new("🔒 Chế độ mật khẩu: Tắt gợi ý từ, tắt học từ & ẩn Quick-Paste")
                                .size(12.0)
                                .color(text_secondary),
                        );
                    } else {
                        // Word suggestions
                        let sugs = self.engine.suggestions(4);
                        if !sugs.is_empty() {
                            for sug in sugs {
                                let label = if sug.kind == SuggestionKind::Autocorrect {
                                    format!("✨ {}", sug.word)
                                } else {
                                    sug.word.clone()
                                };
                                let pill = egui::Button::new(
                                    RichText::new(label).size(12.5).color(text_primary),
                                )
                                .fill(rgb(pal.key_bg, 240))
                                .rounding(Rounding::same(12.0));
                                if ui.add(pill).clicked() {
                                    let out = self.engine.apply_suggestion(&sug.word);
                                    self.apply_output(out);
                                }
                            }
                        } else if let Some(clip) = self.engine.quick_paste_item().cloned() {
                            // Quick-Paste Pill
                            let paste_label = format!("📋 {}: {}", clip.kind.label(), clip.preview);
                            let pill = egui::Button::new(
                                RichText::new(paste_label).size(12.0).color(text_primary),
                            )
                            .fill(rgb(pal.key_bg, 240))
                            .stroke(Stroke::new(1.0_f32, accent))
                            .rounding(Rounding::same(12.0));
                            if ui
                                .add(pill)
                                .on_hover_text("Bấm để dán nhanh")
                                .clicked()
                            {
                                let out = self.engine.commit_quick_paste(&clip.text);
                                self.apply_output(out);
                            }
                        } else {
                            ui.label(
                                RichText::new("Sẵn sàng · Gợi ý từ & Paste nhanh sẽ hiển thị tại đây")
                                    .size(12.0)
                                    .color(text_secondary),
                            );
                        }
                    }
                });
            });
    }

    fn render_keyboard(&mut self, ui: &mut Ui) {
        let cfg = self.engine.config.clone();
        let pal = cfg.resolved_colors();
        let key_h = cfg.key_height;
        let gap = cfg.key_gap;
        let radius = cfg.key_radius;
        let key_alpha = (cfg.key_opacity.clamp(0.4, 1.0) * 255.0) as u8;

        let total_height = key_h * 4.0 + gap * 3.0 + 24.0;
        let available_w = ui.available_width().max(520.0);
        let (board_rect, _) =
            ui.allocate_exact_size(Vec2::new(available_w, total_height), Sense::hover());

        let painter = ui.painter().with_clip_rect(board_rect.expand(48.0));
        paint_keyboard_background(
            &painter,
            board_rect,
            &cfg.background,
            &pal,
            self.custom_bg_texture.as_ref(),
            cfg.bg_overlay_dim,
        );

        let inner = board_rect.shrink(12.0);
        let rows: Vec<Vec<(&str, &str, f32, bool)>> = if !self.symbols_layer {
            let upper = self.engine.shift_active || self.engine.caps_lock;
            let row1 = if upper {
                vec!["Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"]
            } else {
                vec!["q", "w", "e", "r", "t", "y", "u", "i", "o", "p"]
            };
            let row2 = if upper {
                vec!["A", "S", "D", "F", "G", "H", "J", "K", "L"]
            } else {
                vec!["a", "s", "d", "f", "g", "h", "j", "k", "l"]
            };
            let row3_letters = if upper {
                vec!["Z", "X", "C", "V", "B", "N", "M"]
            } else {
                vec!["z", "x", "c", "v", "b", "n", "m"]
            };

            let mut r3: Vec<(&str, &str, f32, bool)> = vec![("shift", "⇧", 1.45, true)];
            for l in row3_letters {
                r3.push((l, l, 1.0, false));
            }
            r3.push(("backspace", "⌫", 1.45, true));

            vec![
                row1.into_iter().map(|k| (k, k, 1.0, false)).collect(),
                row2.into_iter().map(|k| (k, k, 1.0, false)).collect(),
                r3,
                vec![
                    ("symbols", "?123", 1.3, true),
                    (",", ",", 0.9, false),
                    ("lang_switch", "🌐", 1.0, true),
                    ("space", "SPACE", 4.6, false),
                    (".", ".", 0.9, false),
                    ("enter", "↵", 1.5, true),
                ],
            ]
        } else {
            vec![
                vec!["1", "2", "3", "4", "5", "6", "7", "8", "9", "0"]
                    .into_iter()
                    .map(|k| (k, k, 1.0, false))
                    .collect(),
                vec!["@", "#", "$", "%", "&", "-", "+", "(", ")"]
                    .into_iter()
                    .map(|k| (k, k, 1.0, false))
                    .collect(),
                vec![
                    ("symbols", "ABC", 1.45, true),
                    ("*", "*", 1.0, false),
                    ("\"", "\"", 1.0, false),
                    ("'", "'", 1.0, false),
                    (":", ":", 1.0, false),
                    (";", ";", 1.0, false),
                    ("!", "!", 1.0, false),
                    ("?", "?", 1.0, false),
                    ("backspace", "⌫", 1.45, true),
                ],
                vec![
                    ("symbols", "ABC", 1.3, true),
                    (",", ",", 0.9, false),
                    ("lang_switch", "🌐", 1.0, true),
                    ("space", "SPACE", 4.6, false),
                    (".", ".", 0.9, false),
                    ("enter", "↵", 1.5, true),
                ],
            ]
        };

        let space_caption = format!(
            "SoftKey · {} · {}",
            self.engine.config.input_method.label(),
            self.engine.voice.active_lang.to_uppercase()
        );

        let mut clicked_action: Option<(String, String, egui::Rect)> = None;

        for (row_idx, row) in rows.iter().enumerate() {
            let y = inner.top() + row_idx as f32 * (key_h + gap);
            let total_weight: f32 = row.iter().map(|k| k.2).sum();
            let row_inset = if row_idx == 1 { inner.width() * 0.04 } else { 0.0 };
            let row_w = inner.width() - row_inset * 2.0;
            let total_gaps = gap * (row.len().saturating_sub(1) as f32);
            let unit_w = (row_w - total_gaps) / total_weight;

            let mut x = inner.left() + row_inset;
            for &(id, raw_label, weight, is_fn) in row {
                let w = unit_w * weight;
                let base_rect = egui::Rect::from_min_size(egui::Pos2::new(x, y), Vec2::new(w, key_h));
                let scale = self.effects.scale_for(id, cfg.key_effect);
                let rect = egui::Rect::from_center_size(base_rect.center(), base_rect.size() * scale);

                let resp = ui.interact(base_rect, ui.id().with(("key", row_idx, id)), Sense::click());
                let is_hovered = resp.hovered();
                let is_active_shift = id == "shift" && (self.engine.shift_active || self.engine.caps_lock);

                let bg_rgb = if id == "enter" || is_active_shift {
                    pal.accent
                } else if is_fn {
                    pal.key_fn_bg
                } else {
                    pal.key_bg
                };

                let mut fill = rgb(bg_rgb, key_alpha);
                if is_hovered {
                    fill = Color32::from_rgba_unmultiplied(
                        bg_rgb.0.saturating_sub(8),
                        bg_rgb.1.saturating_sub(8),
                        bg_rgb.2.saturating_sub(6),
                        key_alpha,
                    );
                }

                // Soft office elevation shadow
                painter.rect_filled(
                    rect.translate(Vec2::new(0.0, 1.8)),
                    Rounding::same(radius),
                    Color32::from_rgba_unmultiplied(0, 0, 0, if pal.is_dark { 55 } else { 22 }),
                );
                painter.rect_filled(rect, Rounding::same(radius), fill);
                painter.rect_stroke(
                    rect,
                    Rounding::same(radius),
                    Stroke::new(1.0_f32, rgb(pal.key_border, 150)),
                );

                let display_label = if id == "space" {
                    space_caption.as_str()
                } else {
                    raw_label
                };

                let label_color = if id == "enter" || is_active_shift {
                    rgb(pal.accent_text, 255)
                } else if id == "space" {
                    rgb(pal.text_secondary, 255)
                } else {
                    rgb(pal.text_primary, 255)
                };

                let font_size = if id == "space" {
                    12.5
                } else if is_fn {
                    14.5
                } else {
                    (key_h * 0.36).clamp(13.0, 20.0)
                };

                painter.text(
                    rect.center(),
                    Align2::CENTER_CENTER,
                    display_label,
                    FontId::proportional(font_size),
                    label_color,
                );

                if resp.clicked() {
                    clicked_action = Some((id.to_string(), display_label.to_string(), base_rect));
                }

                x += w + gap;
            }
        }

        // Paint animated overlay effects (Ripple / SubtleGlow / KeyPopup)
        self.effects
            .paint_overlays(&painter, cfg.key_effect, &pal, radius);

        if let Some((id, label, rect)) = clicked_action {
            self.effects.trigger(id.clone(), label, rect);
            match id.as_str() {
                "shift" => {
                    if self.engine.shift_active {
                        self.engine.caps_lock = !self.engine.caps_lock;
                        self.engine.shift_active = self.engine.caps_lock;
                    } else if self.engine.caps_lock {
                        self.engine.caps_lock = false;
                    } else {
                        self.engine.shift_active = true;
                    }
                }
                "backspace" => {
                    let out = self.engine.on_backspace();
                    self.apply_output(out);
                }
                "space" => {
                    let out = self.engine.on_space();
                    self.apply_output(out);
                }
                "enter" => {
                    let out = self.engine.on_enter();
                    self.apply_output(out);
                }
                "symbols" => {
                    self.symbols_layer = !self.symbols_layer;
                }
                "lang_switch" => {
                    let next = self.engine.voice.switch_next_ready();
                    self.status_toast =
                        Some(format!("Quick Switch ngôn ngữ: {}", next.to_uppercase()));
                }
                single => {
                    if let Some(ch) = single.chars().next() {
                        let out = self.engine.on_key_char(ch);
                        self.apply_output(out);
                    }
                }
            }
        }
    }

    fn render_settings_panel(&mut self, ctx: &egui::Context, ui: &mut Ui) {
        let pal = self.engine.config.resolved_colors();
        Frame::none()
            .fill(rgb(pal.key_bg, 250))
            .stroke(Stroke::new(1.0_f32, rgb(pal.key_border, 255)))
            .rounding(Rounding::same(12.0))
            .inner_margin(Margin::same(12.0))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.selectable_value(&mut self.settings_tab, SettingsTab::Appearance, "🎨 Giao diện & Nền");
                    ui.selectable_value(&mut self.settings_tab, SettingsTab::Typing, "⌨ Bộ gõ & Kích thước");
                    ui.selectable_value(&mut self.settings_tab, SettingsTab::Voice, "🎙 TinyASR & Ngôn ngữ");
                    ui.selectable_value(&mut self.settings_tab, SettingsTab::Security, "🔒 Bảo mật & Paste");
                });
                ui.separator();
                ui.add_space(4.0);

                match self.settings_tab {
                    SettingsTab::Appearance => {
                        ui.label(RichText::new("Bảng màu văn phòng tao nhã:").strong());
                        ui.horizontal_wrapped(|ui| {
                            for p in OfficePalette::ALL {
                                if ui
                                    .selectable_label(self.engine.config.palette == p, p.name())
                                    .clicked()
                                {
                                    self.engine.config.palette = p;
                                }
                            }
                        });

                        ui.add_space(6.0);
                        ui.horizontal(|ui| {
                            ui.label("Màu nhấn tùy chọn:");
                            let cur = self.engine.config.resolved_colors().accent;
                            let mut rgb_arr = [cur.0, cur.1, cur.2];
                            if ui.color_edit_button_srgb(&mut rgb_arr).changed() {
                                self.engine.config.custom_accent =
                                    Some(Rgb(rgb_arr[0], rgb_arr[1], rgb_arr[2]));
                            }
                            if ui.small_button("Mặc định theo chủ đề").clicked() {
                                self.engine.config.custom_accent = None;
                            }
                        });

                        ui.add_space(6.0);
                        ui.label(RichText::new("Ảnh nền cơ bản tích hợp:").strong());
                        ui.horizontal_wrapped(|ui| {
                            for preset in BackgroundPreset::builtin_list() {
                                if ui
                                    .selectable_label(
                                        &self.engine.config.background == preset,
                                        preset.label(),
                                    )
                                    .clicked()
                                {
                                    self.engine.config.background = preset.clone();
                                }
                            }
                        });

                        ui.add_space(6.0);
                        ui.horizontal(|ui| {
                            ui.label("Ảnh nền từ máy (.png/.jpg):");
                            ui.text_edit_singleline(&mut self.custom_bg_path_input);
                            if ui.button("Áp dụng ảnh").clicked() {
                                let p = self.custom_bg_path_input.clone();
                                self.load_custom_background(ctx, &p);
                            }
                        });
                        if let Some(err) = &self.custom_bg_error {
                            ui.label(RichText::new(err).color(Color32::from_rgb(185, 65, 65)));
                        }

                        ui.horizontal(|ui| {
                            ui.add(
                                egui::Slider::new(&mut self.engine.config.key_opacity, 0.45..=1.0)
                                    .text("Độ đậm phím"),
                            );
                            ui.add(
                                egui::Slider::new(&mut self.engine.config.bg_overlay_dim, 0.0..=0.65)
                                    .text("Lớp phủ dịu nền"),
                            );
                        });
                    }
                    SettingsTab::Typing => {
                        ui.horizontal(|ui| {
                            ui.label("Kiểu gõ:");
                            for m in [
                                InputMethod::Telex,
                                InputMethod::Vni,
                                InputMethod::Viqr,
                                InputMethod::Plain,
                            ] {
                                if ui
                                    .selectable_label(self.engine.config.input_method == m, m.label())
                                    .clicked()
                                {
                                    self.engine.set_input_method(m);
                                }
                            }
                        });

                        ui.horizontal_wrapped(|ui| {
                            if ui
                                .checkbox(&mut self.engine.config.autocorrect, "Sửa lỗi chính tả")
                                .changed()
                                | ui.checkbox(&mut self.engine.config.suggestions, "Gợi ý từ thông minh")
                                    .changed()
                                | ui.checkbox(&mut self.engine.config.macros_enabled, "Gõ tắt (k->không, dc->được)")
                                    .changed()
                                | ui.checkbox(&mut self.engine.config.quick_paste, "Gợi ý Paste nhanh")
                                    .changed()
                            {
                                self.engine.sync_config();
                            }
                        });

                        ui.add_space(6.0);
                        ui.label(RichText::new("Hiệu ứng khi ấn phím:").strong());
                        ui.horizontal_wrapped(|ui| {
                            for eff in KeyPressEffect::ALL {
                                if ui
                                    .selectable_label(self.engine.config.key_effect == eff, eff.label())
                                    .clicked()
                                {
                                    self.engine.config.key_effect = eff;
                                }
                            }
                        });

                        ui.add_space(6.0);
                        ui.horizontal(|ui| {
                            ui.label("Kích thước phím:");
                            for preset in [
                                KeySizePreset::Compact,
                                KeySizePreset::Comfort,
                                KeySizePreset::Spacious,
                            ] {
                                if ui
                                    .selectable_label(
                                        self.engine.config.size_preset == preset,
                                        preset.label(),
                                    )
                                    .clicked()
                                {
                                    self.engine.config.apply_size_preset(preset);
                                }
                            }
                        });
                        ui.horizontal(|ui| {
                            if ui
                                .add(
                                    egui::Slider::new(&mut self.engine.config.key_height, 36.0..=64.0)
                                        .text("Cao"),
                                )
                                .changed()
                                | ui.add(
                                    egui::Slider::new(&mut self.engine.config.key_gap, 3.0..=10.0)
                                        .text("Khoảng cách"),
                                )
                                .changed()
                                | ui.add(
                                    egui::Slider::new(&mut self.engine.config.key_radius, 4.0..=16.0)
                                        .text("Bo góc"),
                                )
                                .changed()
                            {
                                self.engine.config.size_preset = KeySizePreset::Custom;
                            }
                        });
                    }
                    SettingsTab::Voice => {
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new(format!(
                                    "Engine: {} · RAM đang dùng: {:.1} MB",
                                    self.engine.voice.backend_name(),
                                    self.engine.voice.estimated_ram_mb()
                                ))
                                .strong(),
                            );
                            if self.engine.voice.is_model_loaded()
                                && ui.button("Giải phóng RAM ngay").clicked()
                            {
                                self.engine.voice.unload_now();
                                self.status_toast =
                                    Some("Đã giải phóng mô hình TinyASR khỏi RAM (0.0 MB).".into());
                            }
                        });

                        ui.checkbox(
                            &mut self.engine.voice.auto_detect_lid,
                            "Tự động nhận diện ngôn ngữ nói (tinylid ~4 MB)",
                        );

                        ui.add_space(4.0);
                        ui.label(
                            RichText::new("Danh sách Ready Languages (tick để thêm vào nút chuyển nhanh 🌐):")
                                .strong(),
                        );

                        let langs_snapshot = self.engine.voice.languages.clone();
                        let active_code = self.engine.voice.active_lang.clone();
                        egui::Grid::new("ready_langs_grid")
                            .striped(true)
                            .spacing([14.0, 4.0])
                            .show(ui, |ui| {
                                ui.strong("Ready");
                                ui.strong("Ngôn ngữ");
                                ui.strong("Gói TinyASR INT4");
                                ui.strong("Kích thước");
                                ui.strong("Chọn nhanh");
                                ui.end_row();

                                for lang in langs_snapshot {
                                    let mut ready = lang.in_ready_list;
                                    if ui.checkbox(&mut ready, "").changed() {
                                        self.engine.voice.set_ready(&lang.code, ready);
                                    }
                                    ui.label(format!("{} ({})", lang.native_name, lang.code.to_uppercase()));
                                    ui.label(&lang.tinyasr_pack);
                                    ui.label(format!("~{} MiB", lang.model_size_mb));
                                    let is_cur = lang.code == active_code;
                                    if ui
                                        .selectable_label(is_cur, if is_cur { "Đang dùng" } else { "Dùng ngay" })
                                        .clicked()
                                    {
                                        self.engine.voice.select_language(&lang.code);
                                    }
                                    ui.end_row();
                                }
                            });
                    }
                    SettingsTab::Security => {
                        ui.label(
                            RichText::new("Tiêu chuẩn an toàn Zero-Password-Storage:")
                                .strong(),
                        );
                        ui.label("• Tuyệt đối không lưu mật khẩu: khi vào ô Password, lõi Rust tắt học từ, tắt gợi ý, tắt IME buffer và ghi đè RAM (zeroize) ngay lập tức.");
                        ui.label("• 100% xử lý cục bộ (offline-first): không gửi lịch sử gõ lên máy chủ.");
                        ui.label(format!(
                            "• Từ đã học trong phiên (chỉ ở chế độ Normal): {} từ",
                            self.engine.spell.learned_count()
                        ));

                        ui.add_space(6.0);
                        ui.horizontal_wrapped(|ui| {
                            if ui.button("Xóa từ đã học").clicked() {
                                self.engine.spell.clear_learned();
                                self.status_toast = Some("Đã xóa toàn bộ từ đã học.".into());
                            }
                            if ui.button("Xóa lịch sử Quick-Paste").clicked() {
                                self.engine.clipboard.clear();
                                self.status_toast = Some("Đã xóa sạch bộ nhớ Quick-Paste.".into());
                            }
                            if ui.button("Thử copy OTP (482910)").clicked() {
                                let ok = self
                                    .engine
                                    .clipboard
                                    .push("482910", false, self.engine.context);
                                self.status_toast = Some(if ok {
                                    "Đã thêm OTP 482910 vào Quick-Paste (tự hủy sau 60s).".into()
                                } else {
                                    "Bị chặn do đang ở chế độ bảo mật.".into()
                                });
                            }
                            if ui.button("Thử copy Mật khẩu (P@ssw0rd!2026)").clicked() {
                                let ok = self.engine.clipboard.push(
                                    "P@ssw0rd!2026",
                                    false,
                                    self.engine.context,
                                );
                                self.status_toast = Some(if ok {
                                    "Đã thêm.".into()
                                } else {
                                    "🛡 ĐÃ CHẶN: Bộ lọc bảo mật phát hiện chuỗi giống mật khẩu — không lưu vào Quick-Paste!".into()
                                });
                            }
                        });
                    }
                }
            });
    }
}

impl eframe::App for SoftKeyApp {
    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        self.effects.prune();
        self.engine
            .voice
            .unload_if_idle(self.engine.config.voice_idle_unload_secs);

        let pal = self.engine.config.resolved_colors();
        let panel_frame = Frame::none()
            .fill(rgb(pal.board_bg, 255))
            .inner_margin(Margin::same(14.0));

        egui::CentralPanel::default().frame(panel_frame).show(ctx, |ui| {
            self.render_demo_header(ui);
            ui.add_space(8.0);

            if self.show_settings {
                self.render_settings_panel(ctx, ui);
                ui.add_space(8.0);
            }

            self.render_toolbar(ui);
            ui.add_space(6.0);
            self.render_keyboard(ui);
        });

        if self.effects.is_animating() {
            ctx.request_repaint();
        }
    }
}
