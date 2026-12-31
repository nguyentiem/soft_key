use crate::security::{looks_like_secret, InputContext};
use serde::{Deserialize, Serialize};
use std::collections::VecDeque;
use std::time::{Duration, Instant};
use zeroize::Zeroize;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ClipKind {
    Otp,
    Url,
    Email,
    Text,
}

impl ClipKind {
    pub fn label(self) -> &'static str {
        match self {
            ClipKind::Otp => "OTP",
            ClipKind::Url => "Link",
            ClipKind::Email => "Email",
            ClipKind::Text => "Paste",
        }
    }
}

#[derive(Debug, Clone)]
pub struct ClipItem {
    pub text: String,
    pub preview: String,
    pub kind: ClipKind,
    pub created_at: Instant,
    pub ttl: Duration,
}

impl Drop for ClipItem {
    fn drop(&mut self) {
        self.text.zeroize();
        self.preview.zeroize();
    }
}

/// RAM-only Quick-Paste clipboard manager.
/// Automatically rejects sensitive/password content and expires items after TTL.
#[derive(Debug)]
pub struct ClipboardManager {
    items: VecDeque<ClipItem>,
    max_items: usize,
    default_ttl: Duration,
    pub enabled: bool,
}

impl Default for ClipboardManager {
    fn default() -> Self {
        Self {
            items: VecDeque::with_capacity(10),
            max_items: 10,
            default_ttl: Duration::from_secs(120),
            enabled: true,
        }
    }
}

impl ClipboardManager {
    /// Capture a copied string if allowed by security policy.
    /// Returns `true` if accepted, `false` if blocked for privacy/security.
    pub fn push(&mut self, raw: &str, is_os_sensitive: bool, ctx: InputContext) -> bool {
        if !self.enabled || is_os_sensitive || !ctx.allow_clipboard_capture() {
            return false;
        }
        let trimmed = raw.trim();
        if trimmed.is_empty() || trimmed.len() > 2048 || looks_like_secret(trimmed) {
            return false;
        }

        // Deduplicate
        self.items.retain(|item| item.text != trimmed);

        let kind = classify_clip(trimmed);
        let preview = make_preview(trimmed, 28);
        let ttl = if kind == ClipKind::Otp {
            Duration::from_secs(60)
        } else {
            self.default_ttl
        };

        self.items.push_front(ClipItem {
            text: trimmed.to_string(),
            preview,
            kind,
            created_at: Instant::now(),
            ttl,
        });
        while self.items.len() > self.max_items {
            self.items.pop_back();
        }
        true
    }

    pub fn prune_expired(&mut self) {
        let now = Instant::now();
        self.items
            .retain(|item| now.saturating_duration_since(item.created_at) < item.ttl);
    }

    /// Returns the newest valid Quick-Paste item (hidden automatically in Password fields).
    pub fn quick_paste_item(&mut self, ctx: InputContext) -> Option<&ClipItem> {
        if !self.enabled || ctx.is_password() {
            return None;
        }
        self.prune_expired();
        self.items.front()
    }

    pub fn all_items(&mut self, ctx: InputContext) -> Vec<(String, String, ClipKind)> {
        if !self.enabled || ctx.is_password() {
            return Vec::new();
        }
        self.prune_expired();
        self.items
            .iter()
            .map(|i| (i.preview.clone(), i.text.clone(), i.kind))
            .collect()
    }

    pub fn clear(&mut self) {
        self.items.clear();
    }
}

fn classify_clip(text: &str) -> ClipKind {
    if (4..=8).contains(&text.len()) && text.chars().all(|c| c.is_ascii_digit()) {
        return ClipKind::Otp;
    }
    if text.starts_with("http://") || text.starts_with("https://") {
        return ClipKind::Url;
    }
    if !text.contains(char::is_whitespace) && text.contains('@') && text.contains('.') {
        return ClipKind::Email;
    }
    ClipKind::Text
}

fn make_preview(text: &str, max_chars: usize) -> String {
    let single_line = text.replace(['\n', '\r'], " ");
    let mut chars = single_line.chars();
    let collected: String = chars.by_ref().take(max_chars).collect();
    if chars.next().is_some() {
        format!("{collected}…")
    } else {
        collected
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn classifies_otp_url_email_and_blocks_secrets() {
        let mut mgr = ClipboardManager::default();
        assert!(!mgr.push("P@ssw0rd!2026", false, InputContext::Normal));
        assert!(!mgr.push("normal text", true, InputContext::Normal));
        assert!(!mgr.push("normal text", false, InputContext::Password));

        assert!(mgr.push("482910", false, InputContext::Normal));
        let top = mgr.quick_paste_item(InputContext::Normal).unwrap();
        assert_eq!(top.kind, ClipKind::Otp);
        assert_eq!(top.text, "482910");

        // Hidden in password context
        assert!(mgr.quick_paste_item(InputContext::Password).is_none());
    }
}
