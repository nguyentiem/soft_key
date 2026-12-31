use crate::ime::InputMethod;
use serde::{Deserialize, Serialize};

/// Soft, refined office color palettes (WCAG AA contrast, eye-friendly for long work sessions).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum OfficePalette {
    #[default]
    IvoryPaper,
    MorningSlate,
    SageMist,
    WarmSand,
    TwilightInk,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct Rgb(pub u8, pub u8, pub u8);

#[derive(Debug, Clone, Copy)]
pub struct PaletteColors {
    pub board_bg: Rgb,
    pub key_bg: Rgb,
    pub key_fn_bg: Rgb,
    pub key_border: Rgb,
    pub text_primary: Rgb,
    pub text_secondary: Rgb,
    pub accent: Rgb,
    pub accent_text: Rgb,
    pub toolbar_bg: Rgb,
    pub is_dark: bool,
}

impl OfficePalette {
    pub const ALL: [OfficePalette; 5] = [
        OfficePalette::IvoryPaper,
        OfficePalette::MorningSlate,
        OfficePalette::SageMist,
        OfficePalette::WarmSand,
        OfficePalette::TwilightInk,
    ];

    pub fn name(self) -> &'static str {
        match self {
            OfficePalette::IvoryPaper => "Ivory Paper (Ngà văn phòng)",
            OfficePalette::MorningSlate => "Morning Slate (Xanh sương)",
            OfficePalette::SageMist => "Sage Mist (Xanh xô thơm)",
            OfficePalette::WarmSand => "Warm Sand (Cát ấm)",
            OfficePalette::TwilightInk => "Twilight Ink (Tối dịu)",
        }
    }

    pub fn colors(self) -> PaletteColors {
        match self {
            OfficePalette::IvoryPaper => PaletteColors {
                board_bg: Rgb(244, 242, 237),
                key_bg: Rgb(255, 255, 255),
                key_fn_bg: Rgb(230, 226, 216),
                key_border: Rgb(214, 209, 198),
                text_primary: Rgb(44, 48, 54),
                text_secondary: Rgb(108, 114, 124),
                accent: Rgb(74, 107, 130),
                accent_text: Rgb(255, 255, 255),
                toolbar_bg: Rgb(237, 234, 227),
                is_dark: false,
            },
            OfficePalette::MorningSlate => PaletteColors {
                board_bg: Rgb(234, 239, 245),
                key_bg: Rgb(249, 251, 253),
                key_fn_bg: Rgb(215, 224, 235),
                key_border: Rgb(197, 209, 224),
                text_primary: Rgb(31, 42, 55),
                text_secondary: Rgb(95, 109, 126),
                accent: Rgb(59, 94, 140),
                accent_text: Rgb(255, 255, 255),
                toolbar_bg: Rgb(225, 232, 240),
                is_dark: false,
            },
            OfficePalette::SageMist => PaletteColors {
                board_bg: Rgb(238, 242, 238),
                key_bg: Rgb(250, 251, 249),
                key_fn_bg: Rgb(220, 228, 220),
                key_border: Rgb(200, 212, 200),
                text_primary: Rgb(36, 49, 42),
                text_secondary: Rgb(96, 114, 104),
                accent: Rgb(78, 116, 97),
                accent_text: Rgb(255, 255, 255),
                toolbar_bg: Rgb(229, 235, 229),
                is_dark: false,
            },
            OfficePalette::WarmSand => PaletteColors {
                board_bg: Rgb(245, 239, 230),
                key_bg: Rgb(255, 253, 249),
                key_fn_bg: Rgb(232, 221, 208),
                key_border: Rgb(216, 202, 186),
                text_primary: Rgb(51, 43, 36),
                text_secondary: Rgb(122, 108, 95),
                accent: Rgb(140, 106, 74),
                accent_text: Rgb(255, 255, 255),
                toolbar_bg: Rgb(238, 230, 219),
                is_dark: false,
            },
            OfficePalette::TwilightInk => PaletteColors {
                board_bg: Rgb(30, 34, 41),
                key_bg: Rgb(42, 48, 59),
                key_fn_bg: Rgb(35, 40, 50),
                key_border: Rgb(56, 64, 78),
                text_primary: Rgb(229, 233, 240),
                text_secondary: Rgb(148, 159, 176),
                accent: Rgb(122, 162, 196),
                accent_text: Rgb(22, 26, 32),
                toolbar_bg: Rgb(25, 29, 36),
                is_dark: true,
            },
        }
    }
}

/// Built-in lightweight procedural backgrounds + user custom image path.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum BackgroundPreset {
    #[default]
    Solid,
    IvorySilk,
    MorningMist,
    SageLinen,
    OfficeGrid,
    TwilightHorizon,
    CustomImage(String),
}

impl BackgroundPreset {
    pub fn builtin_list() -> &'static [BackgroundPreset] {
        &[
            BackgroundPreset::Solid,
            BackgroundPreset::IvorySilk,
            BackgroundPreset::MorningMist,
            BackgroundPreset::SageLinen,
            BackgroundPreset::OfficeGrid,
            BackgroundPreset::TwilightHorizon,
        ]
    }

    pub fn label(&self) -> &'static str {
        match self {
            BackgroundPreset::Solid => "Màu chủ đề (Đơn sắc)",
            BackgroundPreset::IvorySilk => "Lụa Ngà (Ivory Silk)",
            BackgroundPreset::MorningMist => "Sương Sớm (Morning Mist)",
            BackgroundPreset::SageLinen => "Vải Xô Thơm (Sage Linen)",
            BackgroundPreset::OfficeGrid => "Giấy Kẻ Ô Mờ (Office Grid)",
            BackgroundPreset::TwilightHorizon => "Hoàng Hôn Dịu (Twilight)",
            BackgroundPreset::CustomImage(_) => "Ảnh nền tùy chọn",
        }
    }
}

/// Visual feedback effects when pressing a key.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum KeyPressEffect {
    #[default]
    SoftBounce,
    Ripple,
    SubtleGlow,
    KeyPopup,
    None,
}

impl KeyPressEffect {
    pub const ALL: [KeyPressEffect; 5] = [
        KeyPressEffect::SoftBounce,
        KeyPressEffect::Ripple,
        KeyPressEffect::SubtleGlow,
        KeyPressEffect::KeyPopup,
        KeyPressEffect::None,
    ];

    pub fn label(self) -> &'static str {
        match self {
            KeyPressEffect::SoftBounce => "Nhún nhẹ (Soft Bounce)",
            KeyPressEffect::Ripple => "Sóng lan tỏa (Ripple)",
            KeyPressEffect::SubtleGlow => "Viền sáng dịu (Subtle Glow)",
            KeyPressEffect::KeyPopup => "Phóng to phím (Key Popup)",
            KeyPressEffect::None => "Tắt hiệu ứng",
        }
    }
}

/// Key sizing presets.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum KeySizePreset {
    Compact,
    #[default]
    Comfort,
    Spacious,
    Custom,
}

impl KeySizePreset {
    pub fn label(self) -> &'static str {
        match self {
            KeySizePreset::Compact => "Gọn (Compact)",
            KeySizePreset::Comfort => "Văn phòng (Comfort)",
            KeySizePreset::Spacious => "Rộng rãi (Spacious)",
            KeySizePreset::Custom => "Tùy chỉnh",
        }
    }

    pub fn dimensions(self) -> (f32, f32, f32) {
        // (key_height, key_gap, key_radius)
        match self {
            KeySizePreset::Compact => (40.0, 4.0, 7.0),
            KeySizePreset::Comfort => (48.0, 6.0, 9.0),
            KeySizePreset::Spacious => (56.0, 7.0, 11.0),
            KeySizePreset::Custom => (48.0, 6.0, 9.0),
        }
    }
}

/// Complete serializable user configuration for SoftKey.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct KeyboardConfig {
    pub palette: OfficePalette,
    pub custom_accent: Option<Rgb>,
    pub background: BackgroundPreset,
    pub key_opacity: f32,
    pub bg_overlay_dim: f32,
    pub key_effect: KeyPressEffect,
    pub size_preset: KeySizePreset,
    pub key_height: f32,
    pub key_gap: f32,
    pub key_radius: f32,
    pub input_method: InputMethod,
    pub autocorrect: bool,
    pub suggestions: bool,
    pub quick_paste: bool,
    pub macros_enabled: bool,
    pub voice_idle_unload_secs: u64,
}

impl Default for KeyboardConfig {
    fn default() -> Self {
        let (key_height, key_gap, key_radius) = KeySizePreset::Comfort.dimensions();
        Self {
            palette: OfficePalette::IvoryPaper,
            custom_accent: None,
            background: BackgroundPreset::IvorySilk,
            key_opacity: 0.94,
            bg_overlay_dim: 0.12,
            key_effect: KeyPressEffect::SoftBounce,
            size_preset: KeySizePreset::Comfort,
            key_height,
            key_gap,
            key_radius,
            input_method: InputMethod::Telex,
            autocorrect: false,
            suggestions: true,
            quick_paste: true,
            macros_enabled: true,
            voice_idle_unload_secs: 60,
        }
    }
}

impl KeyboardConfig {
    pub fn apply_size_preset(&mut self, preset: KeySizePreset) {
        self.size_preset = preset;
        if preset != KeySizePreset::Custom {
            let (h, g, r) = preset.dimensions();
            self.key_height = h;
            self.key_gap = g;
            self.key_radius = r;
        }
    }

    pub fn resolved_colors(&self) -> PaletteColors {
        let mut c = self.palette.colors();
        if let Some(accent) = self.custom_accent {
            c.accent = accent;
        }
        c
    }
}
