pub mod clipboard;
pub mod engine;
pub mod ime;
pub mod security;
pub mod spell;
pub mod theme;
pub mod voice;

pub use clipboard::{ClipItem, ClipKind, ClipboardManager};
pub use engine::{EngineOutput, KeyboardEngine};
pub use ime::{ImeEngine, InputMethod};
pub use security::{InputContext, SecureBuffer};
pub use spell::{Suggestion, SuggestionEngine, SuggestionKind};
pub use theme::{
    BackgroundPreset, KeyPressEffect, KeySizePreset, KeyboardConfig, OfficePalette, PaletteColors,
    Rgb,
};
pub use voice::{
    tinyasr_pack_for_lang, NativeTinyAsrEngine, TinyAsrBackend, VoiceController, VoiceLanguage,
    VoiceState,
};
