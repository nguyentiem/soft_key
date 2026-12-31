use crate::security::InputContext;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum SuggestionKind {
    Exact,
    Prefix,
    Autocorrect,
    Emoji,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Suggestion {
    pub word: String,
    pub kind: SuggestionKind,
}

/// Compact built-in Vietnamese + English office vocabulary (~3 KB in binary, zero external files).
const CORE_VOCAB: &[(&str, u32)] = &[
    // Vietnamese high-frequency office & daily words
    ("không", 980),
    ("được", 960),
    ("người", 940),
    ("công", 930),
    ("việc", 920),
    ("tiếng", 900),
    ("Việt", 890),
    ("bàn", 880),
    ("phím", 875),
    ("mềm", 860),
    ("văn", 855),
    ("phòng", 850),
    ("chào", 845),
    ("cảm", 840),
    ("ơn", 835),
    ("xin", 830),
    ("anh", 825),
    ("chị", 820),
    ("bạn", 815),
    ("chúng", 810),
    ("tôi", 805),
    ("gửi", 800),
    ("báo", 795),
    ("cáo", 790),
    ("họp", 785),
    ("lịch", 780),
    ("trình", 775),
    ("dự", 770),
    ("án", 765),
    ("kế", 760),
    ("hoạch", 755),
    ("tài", 750),
    ("liệu", 745),
    ("hệ", 740),
    ("thống", 735),
    ("bảo", 730),
    ("mật", 725),
    ("an", 720),
    ("toàn", 715),
    ("nhanh", 710),
    ("nhẹ", 705),
    ("giao", 700),
    ("diện", 695),
    ("ngôn", 690),
    ("ngữ", 685),
    ("giọng", 680),
    ("nói", 675),
    ("chính", 670),
    ("tả", 665),
    ("thời", 660),
    ("gian", 655),
    ("ngày", 650),
    ("hôm", 645),
    ("nay", 640),
    ("tuần", 635),
    ("tháng", 630),
    ("năm", 625),
    ("hoàn", 620),
    ("thành", 615),
    ("kiểm", 610),
    ("tra", 605),
    ("xác", 600),
    ("nhận", 595),
    ("cập", 590),
    ("nhật", 585),
    ("triển", 580),
    ("khai", 575),
    ("thiết", 570),
    ("phát", 565),
    ("nâng", 560),
    ("cấp", 555),
    ("hỗ", 550),
    ("trợ", 545),
    ("khách", 540),
    ("hàng", 535),
    ("đối", 530),
    ("tác", 525),
    ("quản", 520),
    ("lý", 515),
    ("nhân", 510),
    ("sự", 505),
    ("chất", 500),
    ("lượng", 495),
    // English high-frequency office words
    ("the", 950),
    ("please", 890),
    ("thanks", 880),
    ("meeting", 870),
    ("report", 860),
    ("project", 850),
    ("schedule", 840),
    ("update", 830),
    ("review", 820),
    ("confirm", 810),
    ("document", 800),
    ("keyboard", 790),
    ("security", 780),
    ("privacy", 770),
    ("voice", 760),
    ("language", 750),
    ("hello", 740),
    ("tomorrow", 730),
    ("attached", 720),
    ("summary", 710),
];

/// Compact Vietnamese + English keyword -> Emoji suggestions.
const EMOJI_MAP: &[(&str, &[&str])] = &[
    ("cười", &["😄", "😂"]),
    ("cuoi", &["😄", "😂"]),
    ("haha", &["😂", "🤣"]),
    ("hihi", &["🤭", "😊"]),
    ("vui", &["😊", "🥳"]),
    ("khóc", &["😢", "😭"]),
    ("khoc", &["😢", "😭"]),
    ("buồn", &["😔", "😢"]),
    ("buon", &["😔", "😢"]),
    ("yêu", &["❤️", "🥰"]),
    ("yeu", &["❤️", "🥰"]),
    ("tim", &["❤️", "💖"]),
    ("thích", &["👍", "😍"]),
    ("thich", &["👍", "😍"]),
    ("ok", &["👌", "👍"]),
    ("được", &["👍", "👌"]),
    ("tốt", &["👍", "✨"]),
    ("tuyệt", &["🤩", "👏"]),
    ("cảm", &["🙏", "💐"]),
    ("ơn", &["🙏", "❤️"]),
    ("chào", &["👋", "😊"]),
    ("chúc", &["🎉", "💐"]),
    ("mừng", &["🥳", "🎉"]),
    ("ngủ", &["😴", "🌙"]),
    ("ăn", &["🍽️", "😋"]),
    ("uống", &["☕", "🥤"]),
    ("cà", &["☕"]),
    ("phê", &["☕"]),
    ("tiền", &["💰", "💵"]),
    ("lửa", &["🔥"]),
    ("cháy", &["🔥"]),
    ("mưa", &["🌧️", "☔"]),
    ("nắng", &["☀️", "😎"]),
    ("hoa", &["🌸", "💐"]),
    ("sao", &["⭐", "✨"]),
    ("nhanh", &["⚡", "🚀"]),
    ("giận", &["😠", "😤"]),
    ("tức", &["😤", "😡"]),
    ("hôn", &["😘", "💋"]),
    ("ôm", &["🤗"]),
    ("vỗ", &["👏"]),
    ("cố", &["💪", "🔥"]),
    ("họp", &["📅", "💼"]),
    ("báo", &["📊", "📝"]),
    ("gửi", &["📩", "✉️"]),
    ("xác", &["✅"]),
    ("nhận", &["✅"]),
    ("smile", &["😊", "😄"]),
    ("laugh", &["😂", "🤣"]),
    ("happy", &["😊", "🥳"]),
    ("cry", &["😢", "😭"]),
    ("sad", &["😔", "😢"]),
    ("love", &["❤️", "🥰"]),
    ("heart", &["❤️", "💖"]),
    ("thanks", &["🙏", "💐"]),
    ("hello", &["👋", "😊"]),
    ("fire", &["🔥"]),
    ("good", &["👍", "✨"]),
    ("coffee", &["☕"]),
    ("sleep", &["😴"]),
    ("angry", &["😠", "😤"]),
    ("clap", &["👏"]),
    ("star", &["⭐", "✨"]),
    ("check", &["✅"]),
];

/// Lightweight spellcheck & word suggestion engine.
/// Strictly respects `InputContext` so private/password words are NEVER learned.
#[derive(Debug, Clone)]
pub struct SuggestionEngine {
    user_freq: HashMap<String, u32>,
    pub autocorrect_enabled: bool,
    pub suggestions_enabled: bool,
    pub learning_enabled: bool,
}

impl Default for SuggestionEngine {
    fn default() -> Self {
        Self {
            user_freq: HashMap::new(),
            autocorrect_enabled: false,
            suggestions_enabled: true,
            learning_enabled: true,
        }
    }
}

impl SuggestionEngine {
    /// Record a committed word to personalize ranking.
    /// HARD GUARD: Does nothing in Password, Sensitive, or Incognito contexts.
    pub fn learn_word(&mut self, word: &str, ctx: InputContext) {
        if !self.learning_enabled || !ctx.allow_learning() {
            return;
        }
        let clean = word.trim();
        if clean.chars().count() < 2 || clean.chars().count() > 32 {
            return;
        }
        if clean.chars().any(|c| c.is_ascii_digit()) {
            return;
        }
        // Cap user dictionary size to keep RAM footprint tiny (< 200 KB)
        if self.user_freq.len() >= 2000 && !self.user_freq.contains_key(clean) {
            return;
        }
        let entry = self.user_freq.entry(clean.to_string()).or_insert(0);
        *entry = entry.saturating_add(15);
    }

    /// Generate up to `limit` ranked suggestions (prefix matches + typo autocorrections).
    pub fn suggest(&self, input: &str, ctx: InputContext, limit: usize) -> Vec<Suggestion> {
        if !self.suggestions_enabled || !ctx.allow_suggestions() || input.is_empty() || limit == 0 {
            return Vec::new();
        }

        let needle = input.to_lowercase();
        let needle_len = needle.chars().count();
        let mut scored: Vec<(i32, Suggestion)> = Vec::new();

        // Helper to evaluate a candidate word
        let mut evaluate = |word: &str, base_freq: u32| {
            let w_lower = word.to_lowercase();
            if w_lower == needle {
                scored.push((
                    20_000 + base_freq as i32,
                    Suggestion {
                        word: word.to_string(),
                        kind: SuggestionKind::Exact,
                    },
                ));
            } else if w_lower.starts_with(&needle) {
                let len_penalty = (w_lower.chars().count().saturating_sub(needle_len)) as i32 * 40;
                scored.push((
                    10_000 + base_freq as i32 - len_penalty,
                    Suggestion {
                        word: word.to_string(),
                        kind: SuggestionKind::Prefix,
                    },
                ));
            } else if self.autocorrect_enabled && needle_len >= 2 {
                let dist = damerau_levenshtein(&needle, &w_lower);
                let max_dist = if needle_len <= 4 { 1 } else { 2 };
                if dist > 0 && dist <= max_dist {
                    let score = 5_000 + base_freq as i32 - (dist as i32 * 1_500);
                    scored.push((
                        score,
                        Suggestion {
                            word: word.to_string(),
                            kind: SuggestionKind::Autocorrect,
                        },
                    ));
                }
            }
        };

        for &(word, freq) in CORE_VOCAB {
            let boost = self.user_freq.get(word).copied().unwrap_or(0);
            evaluate(word, freq + boost);
        }
        for (word, &freq) in &self.user_freq {
            if !CORE_VOCAB.iter().any(|(w, _)| *w == word.as_str()) {
                evaluate(word, 400 + freq);
            }
        }

        scored.sort_by(|a, b| b.0.cmp(&a.0));
        let mut out = Vec::with_capacity(limit);

        // Append matching emoji suggestions first if user typed a matching emotion/object word
        let mut emojis: Vec<Suggestion> = Vec::new();
        for &(kw, icons) in EMOJI_MAP {
            if kw == needle || (needle_len >= 3 && kw.starts_with(&needle)) {
                for &icon in icons {
                    if !emojis.iter().any(|e| e.word == icon) {
                        emojis.push(Suggestion {
                            word: icon.to_string(),
                            kind: SuggestionKind::Emoji,
                        });
                        if emojis.len() >= 2 {
                            break;
                        }
                    }
                }
            }
            if emojis.len() >= 2 {
                break;
            }
        }

        let word_slots = limit.saturating_sub(emojis.len());
        for (_, sug) in scored {
            if out.len() >= word_slots {
                break;
            }
            if !out.iter().any(|s: &Suggestion| s.word == sug.word) {
                out.push(sug);
            }
        }
        out.extend(emojis);
        out
    }

    /// Return the best autocorrect replacement if `input` looks misspelled.
    pub fn best_autocorrect(&self, input: &str, ctx: InputContext) -> Option<String> {
        if !self.autocorrect_enabled || !ctx.allow_suggestions() {
            return None;
        }
        let sugs = self.suggest(input, ctx, 3);
        // Do not autocorrect if the word is already an exact match in dictionary
        if sugs.iter().any(|s| s.kind == SuggestionKind::Exact) {
            return None;
        }
        sugs.into_iter()
            .find(|s| s.kind == SuggestionKind::Autocorrect)
            .map(|s| s.word)
    }

    pub fn learned_count(&self) -> usize {
        self.user_freq.len()
    }

    pub fn clear_learned(&mut self) {
        self.user_freq.clear();
    }
}

/// Optimal String Alignment (restricted Damerau-Levenshtein) distance on Unicode chars.
fn damerau_levenshtein(a: &str, b: &str) -> usize {
    let a: Vec<char> = a.chars().collect();
    let b: Vec<char> = b.chars().collect();
    let n = a.len();
    let m = b.len();
    if n == 0 {
        return m;
    }
    if m == 0 {
        return n;
    }
    if n.abs_diff(m) > 2 {
        return 3;
    }

    let mut dp = vec![vec![0usize; m + 1]; n + 1];
    for (i, row) in dp.iter_mut().enumerate().take(n + 1) {
        row[0] = i;
    }
    for (j, cell) in dp[0].iter_mut().enumerate().take(m + 1) {
        *cell = j;
    }

    for i in 1..=n {
        for j in 1..=m {
            let cost = usize::from(a[i - 1] != b[j - 1]);
            let mut val = (dp[i - 1][j] + 1)
                .min(dp[i][j - 1] + 1)
                .min(dp[i - 1][j - 1] + cost);
            if i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] {
                val = val.min(dp[i - 2][j - 2] + 1);
            }
            dp[i][j] = val;
        }
    }
    dp[n][m]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn suggests_prefix_and_autocorrects_typos() {
        let mut engine = SuggestionEngine::default();
        assert!(!engine.autocorrect_enabled);
        engine.autocorrect_enabled = true;
        let sugs = engine.suggest("cô", InputContext::Normal, 3);
        assert!(sugs.iter().any(|s| s.word == "công"));

        let corrected = engine.best_autocorrect("teh", InputContext::Normal);
        assert_eq!(corrected.as_deref(), Some("the"));

        let vn_corrected = engine.best_autocorrect("côgn", InputContext::Normal);
        assert_eq!(vn_corrected.as_deref(), Some("công"));
    }

    #[test]
    fn never_learns_or_suggests_in_password_context() {
        let mut engine = SuggestionEngine::default();
        engine.learn_word("SuperSecretWord", InputContext::Password);
        engine.learn_word("AnotherSecret", InputContext::Incognito);
        assert_eq!(engine.learned_count(), 0);
        assert!(engine.suggest("cô", InputContext::Password, 3).is_empty());
    }
}
