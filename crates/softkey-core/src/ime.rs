use serde::{Deserialize, Serialize};
use std::collections::HashMap;

/// Supported input methods (Laban Key compatible).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum InputMethod {
    #[default]
    Telex,
    Vni,
    Viqr,
    Plain,
}

impl InputMethod {
    pub fn label(self) -> &'static str {
        match self {
            InputMethod::Telex => "Telex",
            InputMethod::Vni => "VNI",
            InputMethod::Viqr => "VIQR",
            InputMethod::Plain => "EN",
        }
    }

    pub fn next(self) -> Self {
        match self {
            InputMethod::Telex => InputMethod::Vni,
            InputMethod::Vni => InputMethod::Viqr,
            InputMethod::Viqr => InputMethod::Plain,
            InputMethod::Plain => InputMethod::Telex,
        }
    }
}

/// Vietnamese tone marks.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Tone {
    None = 0,
    Acute = 1,    // sắc  (s / 1)
    Grave = 2,    // huyền (f / 2)
    Hook = 3,     // hỏi  (r / 3)
    Tilde = 4,    // ngã  (x / 4)
    DotBelow = 5, // nặng (j / 5)
}

/// Vowel shape modifiers.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum VowelShape {
    Plain,
    Circumflex, // â, ê, ô
    Breve,      // ă
    Horn,       // ơ, ư
}

/// Compact Vietnamese vowel table: (base_lower, shape, [none, acute, grave, hook, tilde, dot])
const VOWEL_TABLE: &[(char, VowelShape, [char; 6])] = &[
    ('a', VowelShape::Plain, ['a', 'á', 'à', 'ả', 'ã', 'ạ']),
    ('a', VowelShape::Breve, ['ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ']),
    ('a', VowelShape::Circumflex, ['â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ']),
    ('e', VowelShape::Plain, ['e', 'é', 'è', 'ẻ', 'ẽ', 'ẹ']),
    ('e', VowelShape::Circumflex, ['ê', 'ế', 'ề', 'ể', 'ễ', 'ệ']),
    ('i', VowelShape::Plain, ['i', 'í', 'ì', 'ỉ', 'ĩ', 'ị']),
    ('o', VowelShape::Plain, ['o', 'ó', 'ò', 'ỏ', 'õ', 'ọ']),
    ('o', VowelShape::Circumflex, ['ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ']),
    ('o', VowelShape::Horn, ['ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ']),
    ('u', VowelShape::Plain, ['u', 'ú', 'ù', 'ủ', 'ũ', 'ụ']),
    ('u', VowelShape::Horn, ['ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự']),
    ('y', VowelShape::Plain, ['y', 'ý', 'ỳ', 'ỷ', 'ỹ', 'ỵ']),
];

fn decompose_vowel(ch: char) -> Option<(char, VowelShape, Tone, bool)> {
    let is_upper = ch.is_uppercase();
    let lower = ch.to_lowercase().next()?;
    for &(base, shape, forms) in VOWEL_TABLE {
        for (idx, &form) in forms.iter().enumerate() {
            if form == lower {
                let tone = match idx {
                    0 => Tone::None,
                    1 => Tone::Acute,
                    2 => Tone::Grave,
                    3 => Tone::Hook,
                    4 => Tone::Tilde,
                    5 => Tone::DotBelow,
                    _ => Tone::None,
                };
                return Some((base, shape, tone, is_upper));
            }
        }
    }
    None
}

fn compose_vowel(base: char, shape: VowelShape, tone: Tone, is_upper: bool) -> Option<char> {
    for &(b, s, forms) in VOWEL_TABLE {
        if b == base && s == shape {
            let lower = forms[tone as usize];
            return if is_upper {
                lower.to_uppercase().next()
            } else {
                Some(lower)
            };
        }
    }
    None
}

/// Vietnamese IME engine with Telex/VNI/VIQR support, free tone placement,
/// double-key escape (for English words), and text-expansion macros.
#[derive(Debug, Clone)]
pub struct ImeEngine {
    pub method: InputMethod,
    pub macros_enabled: bool,
    pub macros: HashMap<String, String>,
}

impl Default for ImeEngine {
    fn default() -> Self {
        let mut macros = HashMap::new();
        macros.insert("k".into(), "không".into());
        macros.insert("ko".into(), "không".into());
        macros.insert("dc".into(), "được".into());
        macros.insert("đc".into(), "được".into());
        macros.insert("ntn".into(), "như thế nào".into());
        macros.insert("tks".into(), "cảm ơn".into());
        macros.insert("v/v".into(), "về việc".into());
        Self {
            method: InputMethod::Telex,
            macros_enabled: true,
            macros,
        }
    }
}

impl ImeEngine {
    /// Process a single character into the current word buffer.
    /// Returns the transformed word.
    pub fn process_char(&self, current_word: &str, ch: char) -> String {
        if self.method == InputMethod::Plain || current_word.is_empty() {
            let mut out = String::with_capacity(current_word.len() + ch.len_utf8());
            out.push_str(current_word);
            out.push(ch);
            return out;
        }

        let mut chars: Vec<char> = current_word.chars().collect();
        let lower = ch.to_ascii_lowercase();

        // 1. Handle 'd' -> 'đ' (and double-key escape 'đ' + 'd' -> 'dd')
        let is_d_stroke = match self.method {
            InputMethod::Telex => lower == 'd',
            InputMethod::Vni => ch == '9',
            InputMethod::Viqr => lower == 'd',
            InputMethod::Plain => false,
        };
        if is_d_stroke {
            if let Some(res) = try_toggle_d(&mut chars, ch) {
                return res;
            }
        }

        // 2. Handle vowel shape modifiers (â, ê, ô, ă, ơ, ư)
        if let Some(res) = self.try_apply_vowel_modifier(&mut chars, ch) {
            return res;
        }

        // 3. Handle tone marks (s, f, r, x, j, z / 1..5, 0 / ' ` ? ~ .)
        if let Some(tone) = self.map_tone_key(ch) {
            if let Some(res) = try_apply_tone(&mut chars, tone, ch) {
                return res;
            }
        }

        // Default: append raw character
        chars.push(ch);
        chars.into_iter().collect()
    }

    /// Expand a text-expansion macro if enabled and matched on word boundary (space/enter).
    pub fn expand_macro(&self, word: &str) -> Option<String> {
        if !self.macros_enabled || word.is_empty() {
            return None;
        }
        let lower = word.to_lowercase();
        let expanded = self.macros.get(&lower)?;
        // Preserve leading capitalization if the user typed e.g. "Dc" -> "Được"
        let first_upper = word.chars().next().is_some_and(|c| c.is_uppercase());
        if first_upper {
            let mut c = expanded.chars();
            let mut res = String::with_capacity(expanded.len());
            if let Some(first) = c.next() {
                res.extend(first.to_uppercase());
                res.push_str(c.as_str());
            }
            Some(res)
        } else {
            Some(expanded.clone())
        }
    }

    fn map_tone_key(&self, ch: char) -> Option<Tone> {
        match self.method {
            InputMethod::Telex => match ch.to_ascii_lowercase() {
                's' => Some(Tone::Acute),
                'f' => Some(Tone::Grave),
                'r' => Some(Tone::Hook),
                'x' => Some(Tone::Tilde),
                'j' => Some(Tone::DotBelow),
                'z' => Some(Tone::None),
                _ => None,
            },
            InputMethod::Vni => match ch {
                '1' => Some(Tone::Acute),
                '2' => Some(Tone::Grave),
                '3' => Some(Tone::Hook),
                '4' => Some(Tone::Tilde),
                '5' => Some(Tone::DotBelow),
                '0' => Some(Tone::None),
                _ => None,
            },
            InputMethod::Viqr => match ch {
                '\'' => Some(Tone::Acute),
                '`' => Some(Tone::Grave),
                '?' => Some(Tone::Hook),
                '~' => Some(Tone::Tilde),
                '.' => Some(Tone::DotBelow),
                _ => None,
            },
            InputMethod::Plain => None,
        }
    }

    fn try_apply_vowel_modifier(&self, chars: &mut Vec<char>, ch: char) -> Option<String> {
        let lower = ch.to_ascii_lowercase();
        match self.method {
            InputMethod::Telex => match lower {
                'a' | 'e' | 'o' => {
                    // Find matching vowel in the syllable for circumflex (aa->â, ee->ê, oo->ô)
                    for i in (0..chars.len()).rev() {
                        if let Some((base, shape, tone, is_upper)) = decompose_vowel(chars[i]) {
                            if base == lower {
                                if shape == VowelShape::Plain {
                                    chars[i] =
                                        compose_vowel(base, VowelShape::Circumflex, tone, is_upper)?;
                                    reposition_tone(chars);
                                    return Some(chars.iter().collect());
                                } else if shape == VowelShape::Circumflex {
                                    // Double-key escape: â + a -> aa
                                    chars[i] =
                                        compose_vowel(base, VowelShape::Plain, tone, is_upper)?;
                                    chars.push(ch);
                                    return Some(chars.iter().collect());
                                }
                            }
                        }
                    }
                    None
                }
                'w' => apply_horn_or_breve(chars, ch),
                _ => None,
            },
            InputMethod::Vni => match ch {
                '6' => apply_circumflex_any(chars, ch),
                '7' => apply_horn_only(chars, ch),
                '8' => apply_breve_only(chars, ch),
                _ => None,
            },
            InputMethod::Viqr => match ch {
                '^' => apply_circumflex_any(chars, ch),
                '+' => apply_horn_only(chars, ch),
                '(' => apply_breve_only(chars, ch),
                _ => None,
            },
            InputMethod::Plain => None,
        }
    }
}

fn try_toggle_d(chars: &mut Vec<char>, raw_ch: char) -> Option<String> {
    // Only toggle initial 'd'/'D' or 'đ'/'Đ'
    if chars.is_empty() {
        return None;
    }
    match chars[0] {
        'd' => {
            chars[0] = 'đ';
            Some(chars.iter().collect())
        }
        'D' => {
            chars[0] = 'Đ';
            Some(chars.iter().collect())
        }
        'đ' => {
            chars[0] = 'd';
            chars.push(raw_ch);
            Some(chars.iter().collect())
        }
        'Đ' => {
            chars[0] = 'D';
            chars.push(raw_ch);
            Some(chars.iter().collect())
        }
        _ => None,
    }
}

fn apply_circumflex_any(chars: &mut Vec<char>, raw_ch: char) -> Option<String> {
    for i in (0..chars.len()).rev() {
        if let Some((base, shape, tone, is_upper)) = decompose_vowel(chars[i]) {
            if matches!(base, 'a' | 'e' | 'o') {
                if shape == VowelShape::Plain {
                    chars[i] = compose_vowel(base, VowelShape::Circumflex, tone, is_upper)?;
                    reposition_tone(chars);
                    return Some(chars.iter().collect());
                } else if shape == VowelShape::Circumflex {
                    chars[i] = compose_vowel(base, VowelShape::Plain, tone, is_upper)?;
                    chars.push(raw_ch);
                    return Some(chars.iter().collect());
                }
            }
        }
    }
    None
}

fn apply_horn_only(chars: &mut Vec<char>, raw_ch: char) -> Option<String> {
    // Special case: "uo" -> "ươ"
    if apply_uo_horn(chars) {
        reposition_tone(chars);
        return Some(chars.iter().collect());
    }
    for i in (0..chars.len()).rev() {
        if let Some((base, shape, tone, is_upper)) = decompose_vowel(chars[i]) {
            if matches!(base, 'o' | 'u') {
                if shape == VowelShape::Plain {
                    chars[i] = compose_vowel(base, VowelShape::Horn, tone, is_upper)?;
                    reposition_tone(chars);
                    return Some(chars.iter().collect());
                } else if shape == VowelShape::Horn {
                    chars[i] = compose_vowel(base, VowelShape::Plain, tone, is_upper)?;
                    chars.push(raw_ch);
                    return Some(chars.iter().collect());
                }
            }
        }
    }
    None
}

fn apply_breve_only(chars: &mut Vec<char>, raw_ch: char) -> Option<String> {
    for i in (0..chars.len()).rev() {
        if let Some((base, shape, tone, is_upper)) = decompose_vowel(chars[i]) {
            if base == 'a' {
                if shape == VowelShape::Plain {
                    chars[i] = compose_vowel(base, VowelShape::Breve, tone, is_upper)?;
                    reposition_tone(chars);
                    return Some(chars.iter().collect());
                } else if shape == VowelShape::Breve {
                    chars[i] = compose_vowel(base, VowelShape::Plain, tone, is_upper)?;
                    chars.push(raw_ch);
                    return Some(chars.iter().collect());
                }
            }
        }
    }
    None
}

fn apply_horn_or_breve(chars: &mut Vec<char>, raw_ch: char) -> Option<String> {
    // Special case: "uo" -> "ươ" (e.g., "nguo" + 'w' -> "ngươ")
    if apply_uo_horn(chars) {
        reposition_tone(chars);
        return Some(chars.iter().collect());
    }
    for i in (0..chars.len()).rev() {
        if let Some((base, shape, tone, is_upper)) = decompose_vowel(chars[i]) {
            match base {
                'a' => {
                    if shape == VowelShape::Plain {
                        chars[i] = compose_vowel('a', VowelShape::Breve, tone, is_upper)?;
                        reposition_tone(chars);
                        return Some(chars.iter().collect());
                    } else if shape == VowelShape::Breve {
                        chars[i] = compose_vowel('a', VowelShape::Plain, tone, is_upper)?;
                        chars.push(raw_ch);
                        return Some(chars.iter().collect());
                    }
                }
                'o' | 'u' => {
                    if shape == VowelShape::Plain {
                        chars[i] = compose_vowel(base, VowelShape::Horn, tone, is_upper)?;
                        reposition_tone(chars);
                        return Some(chars.iter().collect());
                    } else if shape == VowelShape::Horn {
                        chars[i] = compose_vowel(base, VowelShape::Plain, tone, is_upper)?;
                        chars.push(raw_ch);
                        return Some(chars.iter().collect());
                    }
                }
                _ => {}
            }
        }
    }
    None
}

fn apply_uo_horn(chars: &mut [char]) -> bool {
    if chars.len() < 2 {
        return false;
    }
    for i in 0..chars.len() - 1 {
        if let (Some(('u', VowelShape::Plain, t1, u1)), Some(('o', VowelShape::Plain, t2, u2))) =
            (decompose_vowel(chars[i]), decompose_vowel(chars[i + 1]))
        {
            if let (Some(c1), Some(c2)) = (
                compose_vowel('u', VowelShape::Horn, t1, u1),
                compose_vowel('o', VowelShape::Horn, t2, u2),
            ) {
                chars[i] = c1;
                chars[i + 1] = c2;
                return true;
            }
        }
    }
    false
}

/// Find the optimal vowel index to place a Vietnamese tone mark (modern orthography).
fn find_tone_target(chars: &[char]) -> Option<usize> {
    let mut vowel_indices: Vec<(usize, char, VowelShape)> = Vec::new();
    for (i, &c) in chars.iter().enumerate() {
        if let Some((base, shape, _, _)) = decompose_vowel(c) {
            // Skip 'u' in "qu" and 'i' in "gi" when followed by another vowel
            let prev_lower = if i > 0 {
                chars[i - 1].to_ascii_lowercase()
            } else {
                '\0'
            };
            let has_next_vowel = i + 1 < chars.len() && decompose_vowel(chars[i + 1]).is_some();
            if (prev_lower == 'q' && base == 'u' && has_next_vowel)
                || (prev_lower == 'g' && base == 'i' && has_next_vowel)
            {
                continue;
            }
            vowel_indices.push((i, base, shape));
        }
    }

    if vowel_indices.is_empty() {
        return None;
    }
    if vowel_indices.len() == 1 {
        return Some(vowel_indices[0].0);
    }

    // Priority 1: vowels with shape modifier (ê, ơ, ô, â, ă, ư)
    // For "ươ", place tone on 'ơ'
    for &(idx, base, shape) in vowel_indices.iter().rev() {
        if shape != VowelShape::Plain && (base == 'e' || base == 'o' || base == 'a') {
            return Some(idx);
        }
    }
    for &(idx, _, shape) in &vowel_indices {
        if shape != VowelShape::Plain {
            return Some(idx);
        }
    }

    // Priority 2: 3 vowels -> middle vowel (e.g., "khuya", "người")
    if vowel_indices.len() >= 3 {
        return Some(vowel_indices[1].0);
    }

    // Priority 3: 2 plain vowels
    // If there is a trailing consonant (e.g., "hoàn", "toán", "hiển"), place on 2nd vowel.
    // Otherwise in modern orthography ("hòa", "thúy", "tòa"):
    // - oa, oe, uy -> 2nd vowel
    // - ai, ao, au, ay, eo, eu, ia, iu, oi, ua, ui, uu -> 1st vowel
    let (i0, b0, _) = vowel_indices[0];
    let (i1, b1, _) = vowel_indices[1];
    let has_coda = i1 + 1 < chars.len();
    if has_coda {
        return Some(i1);
    }
    match (b0, b1) {
        ('o', 'a') | ('o', 'e') | ('u', 'y') => Some(i1),
        _ => Some(i0),
    }
}

fn reposition_tone(chars: &mut [char]) {
    let mut existing_tone = Tone::None;
    for c in chars.iter_mut() {
        if let Some((base, shape, tone, is_upper)) = decompose_vowel(*c) {
            if tone != Tone::None {
                existing_tone = tone;
                if let Some(plain) = compose_vowel(base, shape, Tone::None, is_upper) {
                    *c = plain;
                }
            }
        }
    }
    if existing_tone != Tone::None {
        if let Some(target) = find_tone_target(chars) {
            if let Some((base, shape, _, is_upper)) = decompose_vowel(chars[target]) {
                if let Some(toned) = compose_vowel(base, shape, existing_tone, is_upper) {
                    chars[target] = toned;
                }
            }
        }
    }
}

fn try_apply_tone(chars: &mut Vec<char>, new_tone: Tone, raw_ch: char) -> Option<String> {
    let target = find_tone_target(chars)?;

    // Check current tone anywhere in the syllable
    let mut current_tone = Tone::None;
    for c in chars.iter_mut() {
        if let Some((base, shape, tone, is_upper)) = decompose_vowel(*c) {
            if tone != Tone::None {
                current_tone = tone;
                *c = compose_vowel(base, shape, Tone::None, is_upper)?;
            }
        }
    }

    // Tone removal key ('z' in Telex, '0' in VNI)
    if new_tone == Tone::None {
        if current_tone != Tone::None {
            return Some(chars.iter().collect());
        }
        return None;
    }

    // Double-key escape: typing the same tone key again removes tone and appends raw char (e.g. "as" + "s" -> "ass" or "as")
    if current_tone == new_tone {
        chars.push(raw_ch);
        return Some(chars.iter().collect());
    }

    let (base, shape, _, is_upper) = decompose_vowel(chars[target])?;
    chars[target] = compose_vowel(base, shape, new_tone, is_upper)?;
    Some(chars.iter().collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn type_word(ime: &ImeEngine, keys: &str) -> String {
        let mut word = String::new();
        for ch in keys.chars() {
            word = ime.process_char(&word, ch);
        }
        word
    }

    #[test]
    fn telex_vietnamese_words() {
        let ime = ImeEngine::default();
        assert_eq!(type_word(&ime, "tieengs"), "tiếng");
        assert_eq!(type_word(&ime, "Vieetj"), "Việt");
        assert_eq!(type_word(&ime, "nguwowif"), "người");
        assert_eq!(type_word(&ime, "dduwowcj"), "được");
        assert_eq!(type_word(&ime, "hoaf"), "hoà");
        assert_eq!(type_word(&ime, "thuyr"), "thuỷ");
        assert_eq!(type_word(&ime, "quas"), "quá");
    }

    #[test]
    fn telex_double_key_escape_for_english() {
        let ime = ImeEngine::default();
        assert_eq!(type_word(&ime, "ass"), "as");
        assert_eq!(type_word(&ime, "ddd"), "dd");
    }

    #[test]
    fn vni_vietnamese_words() {
        let ime = ImeEngine {
            method: InputMethod::Vni,
            ..Default::default()
        };
        assert_eq!(type_word(&ime, "tie6ng1"), "tiếng");
        assert_eq!(type_word(&ime, "d9u7o7c5"), "được");
    }

    #[test]
    fn macro_expansion_preserves_case() {
        let ime = ImeEngine::default();
        assert_eq!(ime.expand_macro("dc").as_deref(), Some("được"));
        assert_eq!(ime.expand_macro("Dc").as_deref(), Some("Được"));
        assert_eq!(ime.expand_macro("k").as_deref(), Some("không"));
    }
}
