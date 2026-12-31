use serde::{Deserialize, Serialize};
use zeroize::Zeroize;

/// Security context of the currently focused input field.
/// On Mobile/Desktop OS IMEs, this is populated from `EditorInfo.inputType` (Android),
/// `isSecureTextEntry` (iOS), or Desktop accessibility/manual Privacy Shield.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum InputContext {
    /// Standard text input (documents, chat, email).
    #[default]
    Normal,
    /// Password field: ZERO storage, ZERO learning, ZERO suggestions, ZERO IME buffering.
    Password,
    /// Sensitive field (PIN, credit card, 2FA code): ZERO storage, ZERO learning.
    Sensitive,
    /// User-enabled incognito mode: IME works, but ZERO learning and ZERO clipboard capture.
    Incognito,
}

impl InputContext {
    /// True if no keystrokes, words, or clipboard items may ever be persisted or learned.
    #[inline]
    pub fn is_zero_storage(self) -> bool {
        !matches!(self, InputContext::Normal)
    }

    /// True if this is a password field where IME transformation and suggestions must be hard-disabled.
    #[inline]
    pub fn is_password(self) -> bool {
        matches!(self, InputContext::Password)
    }

    /// Whether user dictionary learning is permitted.
    #[inline]
    pub fn allow_learning(self) -> bool {
        matches!(self, InputContext::Normal)
    }

    /// Whether spellcheck/word suggestions may be shown.
    #[inline]
    pub fn allow_suggestions(self) -> bool {
        matches!(self, InputContext::Normal | InputContext::Incognito)
    }

    /// Whether Vietnamese IME composition is permitted.
    #[inline]
    pub fn allow_ime_composition(self) -> bool {
        matches!(self, InputContext::Normal | InputContext::Incognito)
    }

    /// Whether clipboard capture into the Quick-Paste bar is permitted.
    #[inline]
    pub fn allow_clipboard_capture(self) -> bool {
        matches!(self, InputContext::Normal)
    }

    /// Whether voice input is permitted (disabled in password fields by default for safety).
    #[inline]
    pub fn allow_voice_input(self) -> bool {
        matches!(self, InputContext::Normal | InputContext::Incognito)
    }

    pub fn display_badge(self) -> &'static str {
        match self {
            InputContext::Normal => "Chuẩn",
            InputContext::Password => "Bảo vệ Mật khẩu (Không lưu)",
            InputContext::Sensitive => "Dữ liệu nhạy cảm (Không lưu)",
            InputContext::Incognito => "Ẩn danh (Không học từ)",
        }
    }
}

/// A composing text buffer that automatically wipes its heap memory to `0x00`
/// whenever cleared or dropped, preventing sensitive keystrokes from lingering in RAM.
#[derive(Debug, Default, Clone)]
pub struct SecureBuffer {
    inner: String,
}

impl SecureBuffer {
    pub fn new() -> Self {
        Self {
            inner: String::with_capacity(32),
        }
    }

    #[inline]
    pub fn as_str(&self) -> &str {
        &self.inner
    }

    #[inline]
    pub fn is_empty(&self) -> bool {
        self.inner.is_empty()
    }

    #[inline]
    pub fn len(&self) -> usize {
        self.inner.len()
    }

    #[inline]
    pub fn push(&mut self, ch: char) {
        self.inner.push(ch);
    }

    #[inline]
    pub fn push_str(&mut self, s: &str) {
        self.inner.push_str(s);
    }

    #[inline]
    pub fn pop(&mut self) -> Option<char> {
        self.inner.pop()
    }

    pub fn replace_with(&mut self, s: &str) {
        self.wipe();
        self.inner.push_str(s);
    }

    /// Explicitly zeroize all bytes in memory before clearing length.
    pub fn wipe(&mut self) {
        self.inner.zeroize();
    }

    /// Take the contents out while zeroizing the internal buffer.
    pub fn take_and_wipe(&mut self) -> String {
        let out = self.inner.clone();
        self.wipe();
        out
    }
}

impl Drop for SecureBuffer {
    fn drop(&mut self) {
        self.wipe();
    }
}

/// Heuristic detector to avoid accidentally caching secrets/passwords in the Quick-Paste bar.
pub fn looks_like_secret(text: &str) -> bool {
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return false;
    }

    // Common API key / token prefixes
    let secret_prefixes = [
        "sk-",
        "pk_",
        "ghp_",
        "gho_",
        "glpat-",
        "xoxb-",
        "xoxp-",
        "AKIA",
        "AIza",
        "Bearer ",
        "-----BEGIN ",
    ];
    if secret_prefixes.iter().any(|p| trimmed.starts_with(p)) {
        return true;
    }

    // High-entropy single-token string without spaces that mixes upper, lower, digit, and symbol
    if !trimmed.contains(char::is_whitespace) && trimmed.len() >= 10 && trimmed.len() <= 64 {
        let has_upper = trimmed.chars().any(|c| c.is_ascii_uppercase());
        let has_lower = trimmed.chars().any(|c| c.is_ascii_lowercase());
        let has_digit = trimmed.chars().any(|c| c.is_ascii_digit());
        let has_symbol = trimmed
            .chars()
            .any(|c| c.is_ascii_punctuation() && c != '-' && c != '_' && c != '.');
        // Exclude normal URLs and real email addresses (local@domain.tld without password punctuation)
        let is_url = trimmed.starts_with("http://") || trimmed.starts_with("https://");
        let is_email = match trimmed.split_once('@') {
            Some((local, domain)) => {
                !local.is_empty()
                    && domain.contains('.')
                    && !domain.contains('@')
                    && trimmed
                        .chars()
                        .all(|c| c.is_ascii_alphanumeric() || matches!(c, '@' | '.' | '_' | '-' | '+'))
            }
            None => false,
        };
        if !is_url && !is_email && has_upper && has_lower && has_digit && has_symbol {
            return true;
        }
    }

    false
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn password_context_locks_all_persistence() {
        let ctx = InputContext::Password;
        assert!(ctx.is_zero_storage());
        assert!(ctx.is_password());
        assert!(!ctx.allow_learning());
        assert!(!ctx.allow_suggestions());
        assert!(!ctx.allow_ime_composition());
        assert!(!ctx.allow_clipboard_capture());
        assert!(!ctx.allow_voice_input());
    }

    #[test]
    fn secure_buffer_wipes_cleanly() {
        let mut buf = SecureBuffer::new();
        buf.push_str("MySecretPass123!");
        assert_eq!(buf.as_str(), "MySecretPass123!");
        buf.wipe();
        assert!(buf.is_empty());
    }

    #[test]
    fn secret_heuristic_catches_passwords_and_tokens_but_allows_urls_and_otp() {
        assert!(looks_like_secret("sk-proj-abc1234567890"));
        assert!(looks_like_secret("P@ssw0rd!2026"));
        assert!(!looks_like_secret("https://example.com/docs"));
        assert!(!looks_like_secret("user@company.vn"));
        assert!(!looks_like_secret("482910"));
        assert!(!looks_like_secret("Xin chào các bạn"));
    }
}
