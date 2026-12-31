use crate::clipboard::{ClipItem, ClipboardManager};
use crate::ime::{ImeEngine, InputMethod};
use crate::security::{InputContext, SecureBuffer};
use crate::spell::{Suggestion, SuggestionEngine};
use crate::theme::KeyboardConfig;
use crate::voice::VoiceController;

/// Output action produced by `KeyboardEngine` for the platform host (Desktop / Android / iOS).
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum EngineOutput {
    /// No text committed yet; `composing` buffer was updated.
    ComposingUpdated,
    /// Commit `text` to the active input field (replacing the current composing word).
    Commit(String),
    /// Delete one character backward from the committed text (when composing buffer is empty).
    DeleteBackward,
    /// Insert a newline / submit.
    Enter,
}

/// Unified, ultra-lightweight keyboard engine facade.
pub struct KeyboardEngine {
    pub config: KeyboardConfig,
    pub context: InputContext,
    pub ime: ImeEngine,
    pub spell: SuggestionEngine,
    pub clipboard: ClipboardManager,
    pub voice: VoiceController,
    composing: SecureBuffer,
    pub shift_active: bool,
    pub caps_lock: bool,
}

impl Default for KeyboardEngine {
    fn default() -> Self {
        Self::new(KeyboardConfig::default())
    }
}

impl KeyboardEngine {
    pub fn new(config: KeyboardConfig) -> Self {
        let mut ime = ImeEngine::default();
        ime.method = config.input_method;
        ime.macros_enabled = config.macros_enabled;

        let mut spell = SuggestionEngine::default();
        spell.autocorrect_enabled = config.autocorrect;
        spell.suggestions_enabled = config.suggestions;

        let mut clipboard = ClipboardManager::default();
        clipboard.enabled = config.quick_paste;

        Self {
            config,
            context: InputContext::Normal,
            ime,
            spell,
            clipboard,
            voice: VoiceController::default(),
            composing: SecureBuffer::new(),
            shift_active: false,
            caps_lock: false,
        }
    }

    /// Synchronize mutable settings from `self.config` into sub-engines.
    pub fn sync_config(&mut self) {
        self.ime.method = self.config.input_method;
        self.ime.macros_enabled = self.config.macros_enabled;
        self.spell.autocorrect_enabled = self.config.autocorrect;
        self.spell.suggestions_enabled = self.config.suggestions;
        self.clipboard.enabled = self.config.quick_paste;
    }

    /// Switch input security context (e.g., when focusing a password field).
    /// Immediately zeroizes the composing buffer and stops voice input if entering Password mode.
    pub fn set_input_context(&mut self, ctx: InputContext) {
        self.composing.wipe();
        self.context = ctx;
        if !ctx.allow_voice_input() {
            self.voice.cancel();
        }
    }

    pub fn composing_text(&self) -> &str {
        self.composing.as_str()
    }

    pub fn set_input_method(&mut self, method: InputMethod) {
        self.config.input_method = method;
        self.ime.method = method;
    }

    pub fn cycle_input_method(&mut self) -> InputMethod {
        let next = self.config.input_method.next();
        self.set_input_method(next);
        next
    }

    /// Handle a printable key press.
    pub fn on_key_char(&mut self, raw_ch: char) -> EngineOutput {
        let ch = if self.shift_active || self.caps_lock {
            raw_ch.to_uppercase().next().unwrap_or(raw_ch)
        } else {
            raw_ch
        };
        if self.shift_active && !self.caps_lock {
            self.shift_active = false;
        }

        // HARD SECURITY GUARD:
        // In Password / Sensitive mode, NEVER buffer, NEVER transform, NEVER learn.
        // Commit character immediately and leave ZERO trace in RAM.
        if !self.context.allow_ime_composition() {
            self.composing.wipe();
            return EngineOutput::Commit(ch.to_string());
        }

        // Word-boundary punctuation commits composing word + punctuation
        if !ch.is_alphabetic() && ch != '\'' && ch != '/' && !is_ime_modifier_char(self.ime.method, ch) {
            let mut out = self.finalize_composing_word();
            out.push(ch);
            return EngineOutput::Commit(out);
        }

        let updated = self.ime.process_char(self.composing.as_str(), ch);
        self.composing.replace_with(&updated);
        EngineOutput::ComposingUpdated
    }

    /// Handle space bar: expand macro or autocorrect, learn word (if Normal), and commit with space.
    pub fn on_space(&mut self) -> EngineOutput {
        if !self.context.allow_ime_composition() || self.composing.is_empty() {
            self.composing.wipe();
            return EngineOutput::Commit(" ".to_string());
        }
        let mut word = self.finalize_composing_word();
        word.push(' ');
        EngineOutput::Commit(word)
    }

    pub fn on_enter(&mut self) -> EngineOutput {
        if self.composing.is_empty() {
            return EngineOutput::Enter;
        }
        let mut word = self.finalize_composing_word();
        word.push('\n');
        EngineOutput::Commit(word)
    }

    pub fn on_backspace(&mut self) -> EngineOutput {
        if self.composing.pop().is_some() {
            EngineOutput::ComposingUpdated
        } else {
            EngineOutput::DeleteBackward
        }
    }

    /// Current ranked word suggestions for the composing buffer.
    pub fn suggestions(&self, limit: usize) -> Vec<Suggestion> {
        self.spell
            .suggest(self.composing.as_str(), self.context, limit)
    }

    /// User tapped a suggestion pill: replace composing word and commit with trailing space.
    pub fn apply_suggestion(&mut self, word: &str) -> EngineOutput {
        self.composing.wipe();
        self.spell.learn_word(word, self.context);
        EngineOutput::Commit(format!("{word} "))
    }

    /// Retrieve top Quick-Paste item if permitted by security context.
    pub fn quick_paste_item(&mut self) -> Option<&ClipItem> {
        self.clipboard.quick_paste_item(self.context)
    }

    /// Commit a quick-paste string (flushing any composing text first).
    pub fn commit_quick_paste(&mut self, clip_text: &str) -> EngineOutput {
        let mut out = if self.composing.is_empty() {
            String::new()
        } else {
            self.finalize_composing_word()
        };
        out.push_str(clip_text);
        EngineOutput::Commit(out)
    }

    fn finalize_composing_word(&mut self) -> String {
        let raw = self.composing.take_and_wipe();
        if raw.is_empty() {
            return raw;
        }
        let final_word = if let Some(expanded) = self.ime.expand_macro(&raw) {
            expanded
        } else if let Some(corrected) = self.spell.best_autocorrect(&raw, self.context) {
            corrected
        } else {
            raw
        };
        // Only learns in `InputContext::Normal`
        self.spell.learn_word(&final_word, self.context);
        final_word
    }
}

fn is_ime_modifier_char(method: InputMethod, ch: char) -> bool {
    match method {
        InputMethod::Vni => matches!(ch, '0'..='9'),
        InputMethod::Viqr => matches!(ch, '^' | '+' | '(' | '\'' | '`' | '?' | '~' | '.'),
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn password_mode_never_buffers_or_learns() {
        let mut engine = KeyboardEngine::default();
        engine.set_input_context(InputContext::Password);

        // Typing 'a' then 'a' in Password mode must NOT turn into 'â' and must commit immediately
        assert_eq!(engine.on_key_char('a'), EngineOutput::Commit("a".into()));
        assert_eq!(engine.on_key_char('a'), EngineOutput::Commit("a".into()));
        assert!(engine.composing_text().is_empty());
        assert_eq!(engine.spell.learned_count(), 0);
        assert!(engine.suggestions(5).is_empty());
    }

    #[test]
    fn normal_mode_composes_vietnamese_and_expands_macros() {
        let mut engine = KeyboardEngine::default();
        for ch in "tieengs".chars() {
            assert_eq!(engine.on_key_char(ch), EngineOutput::ComposingUpdated);
        }
        assert_eq!(engine.composing_text(), "tiếng");
        assert_eq!(engine.on_space(), EngineOutput::Commit("tiếng ".into()));

        for ch in "dc".chars() {
            engine.on_key_char(ch);
        }
        assert_eq!(engine.on_space(), EngineOutput::Commit("được ".into()));
    }
}
