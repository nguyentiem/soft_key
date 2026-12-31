use jni::objects::{JClass, JShortArray, JString};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use softkey_core::{
    tinyasr_pack_for_lang, EngineOutput, InputContext, InputMethod, KeyboardEngine,
    NativeTinyAsrEngine, SuggestionKind, VoiceState,
};
use std::path::Path;
use std::sync::{Mutex, OnceLock};

fn asr_engine() -> &'static Mutex<NativeTinyAsrEngine> {
    static ENGINE: OnceLock<Mutex<NativeTinyAsrEngine>> = OnceLock::new();
    ENGINE.get_or_init(|| Mutex::new(NativeTinyAsrEngine::default()))
}

fn asr_pcm_scratch() -> &'static Mutex<Vec<i16>> {
    static SCRATCH: OnceLock<Mutex<Vec<i16>>> = OnceLock::new();
    SCRATCH.get_or_init(|| Mutex::new(Vec::with_capacity(6400)))
}

fn engine_mut<'a>(ptr: jlong) -> Option<&'a mut KeyboardEngine> {
    if ptr == 0 {
        None
    } else {
        Some(unsafe { &mut *(ptr as *mut KeyboardEngine) })
    }
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn format_output(out: EngineOutput, composing: &str) -> String {
    match out {
        EngineOutput::ComposingUpdated => format!("COMP||{composing}"),
        EngineOutput::Commit(text) => format!("COMMIT|{text}|{composing}"),
        EngineOutput::DeleteBackward => format!("DEL||{composing}"),
        EngineOutput::Enter => format!("ENTER||{composing}"),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeCreate(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    let engine = Box::new(KeyboardEngine::default());
    Box::into_raw(engine) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeDestroy(
    _env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) {
    if ptr != 0 {
        unsafe {
            drop(Box::from_raw(ptr as *mut KeyboardEngine));
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeSetContext(
    _env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    ctx_code: jint,
) {
    if let Some(engine) = engine_mut(ptr) {
        let ctx = match ctx_code {
            1 => InputContext::Password,
            2 => InputContext::Sensitive,
            3 => InputContext::Incognito,
            _ => InputContext::Normal,
        };
        engine.set_input_context(ctx);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeSetInputMethod(
    _env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    method_code: jint,
) {
    if let Some(engine) = engine_mut(ptr) {
        let method = match method_code {
            1 => InputMethod::Vni,
            2 => InputMethod::Viqr,
            3 => InputMethod::Plain,
            _ => InputMethod::Telex,
        };
        engine.set_input_method(method);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeCycleInputMethod(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let label = if let Some(engine) = engine_mut(ptr) {
        engine.cycle_input_method().label()
    } else {
        "Telex"
    };
    to_jstring(&mut env, label)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeSetConfigFlags(
    _env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    autocorrect: jboolean,
    suggestions: jboolean,
    macros: jboolean,
    quick_paste: jboolean,
) {
    if let Some(engine) = engine_mut(ptr) {
        engine.config.autocorrect = autocorrect != JNI_FALSE;
        engine.config.suggestions = suggestions != JNI_FALSE;
        engine.config.macros_enabled = macros != JNI_FALSE;
        engine.config.quick_paste = quick_paste != JNI_FALSE;
        engine.sync_config();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeOnKeyChar(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    ch_str: JString,
) -> jstring {
    let input: String = match env.get_string(&ch_str) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "COMP||"),
    };
    let resp = if let (Some(engine), Some(ch)) = (engine_mut(ptr), input.chars().next()) {
        let out = engine.on_key_char(ch);
        format_output(out, engine.composing_text())
    } else {
        "COMP||".to_string()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeOnSpace(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let resp = if let Some(engine) = engine_mut(ptr) {
        let out = engine.on_space();
        format_output(out, engine.composing_text())
    } else {
        "COMMIT| |".to_string()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeOnBackspace(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let resp = if let Some(engine) = engine_mut(ptr) {
        let out = engine.on_backspace();
        format_output(out, engine.composing_text())
    } else {
        "DEL||".to_string()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeOnEnter(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let resp = if let Some(engine) = engine_mut(ptr) {
        let out = engine.on_enter();
        format_output(out, engine.composing_text())
    } else {
        "ENTER||".to_string()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeGetSuggestions(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let resp = if let Some(engine) = engine_mut(ptr) {
        engine
            .suggestions(5)
            .into_iter()
            .map(|s| {
                let prefix = if s.kind == SuggestionKind::Autocorrect {
                    "*"
                } else {
                    ""
                };
                format!("{prefix}{}", s.word)
            })
            .collect::<Vec<_>>()
            .join("\n")
    } else {
        String::new()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeApplySuggestion(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    word: JString,
) -> jstring {
    let w: String = match env.get_string(&word) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "COMP||"),
    };
    let resp = if let Some(engine) = engine_mut(ptr) {
        let out = engine.apply_suggestion(&w);
        format_output(out, engine.composing_text())
    } else {
        "COMP||".to_string()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativePushClipboard(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    text: JString,
    is_sensitive: jboolean,
) -> jboolean {
    let raw: String = match env.get_string(&text) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    if let Some(engine) = engine_mut(ptr) {
        if engine
            .clipboard
            .push(&raw, is_sensitive != JNI_FALSE, engine.context)
        {
            return JNI_TRUE;
        }
    }
    JNI_FALSE
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeGetQuickPaste(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let resp = if let Some(engine) = engine_mut(ptr) {
        if let Some(item) = engine.quick_paste_item() {
            format!("{}|{}|{}", item.kind.label(), item.preview, item.text)
        } else {
            String::new()
        }
    } else {
        String::new()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeSwitchNextVoiceLang(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let next = if let Some(engine) = engine_mut(ptr) {
        engine.voice.switch_next_ready()
    } else {
        "vi".to_string()
    };
    to_jstring(&mut env, &next)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeSetVoiceLangReady(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    code: JString,
    ready: jboolean,
) -> jboolean {
    let c: String = match env.get_string(&code) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    if let Some(engine) = engine_mut(ptr) {
        if engine.voice.set_ready(&c, ready != JNI_FALSE) {
            return JNI_TRUE;
        }
    }
    JNI_FALSE
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeSelectVoiceLang(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
    code: JString,
) -> jboolean {
    let c: String = match env.get_string(&code) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    if let Some(engine) = engine_mut(ptr) {
        if engine.voice.select_language(&c) {
            return JNI_TRUE;
        }
    }
    JNI_FALSE
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeGetVoiceInfo(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    // Format: active_code|ready_count|is_listening|ram_mb|code:native:ready,...
    let resp = if let Some(engine) = engine_mut(ptr) {
        let listening = matches!(engine.voice.state, VoiceState::Listening { .. });
        let ready_count = engine.voice.ready_languages().len();
        let langs = engine
            .voice
            .languages
            .iter()
            .map(|l| {
                format!(
                    "{}:{}:{}",
                    l.code,
                    l.native_name,
                    if l.in_ready_list { 1 } else { 0 }
                )
            })
            .collect::<Vec<_>>()
            .join(",");
        format!(
            "{}|{}|{}|{:.0}|{}",
            engine.voice.active_lang,
            ready_count,
            if listening { 1 } else { 0 },
            engine.voice.estimated_ram_mb(),
            langs
        )
    } else {
        "vi|3|0|0|vi:Tiếng Việt:1,en:English:1,ja:日本語:1".to_string()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeToggleVoice(
    mut env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) -> jstring {
    let resp = if let Some(engine) = engine_mut(ptr) {
        if matches!(engine.voice.state, VoiceState::Listening { .. }) {
            if let Some(text) = engine.voice.stop_and_commit() {
                format!("COMMITTED|{text}")
            } else {
                "IDLE|".to_string()
            }
        } else {
            match engine.voice.start_listening(engine.context) {
                Ok(()) => format!("STARTED|{}", engine.voice.active_lang),
                Err(msg) => format!("BLOCKED|{msg}"),
            }
        }
    } else {
        "IDLE|".to_string()
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeClearPrivacyData(
    _env: JNIEnv,
    _class: JClass,
    ptr: jlong,
) {
    if let Some(engine) = engine_mut(ptr) {
        engine.spell.clear_learned();
        engine.clipboard.clear();
        engine.voice.unload_now();
    }
    if let Ok(mut asr) = asr_engine().lock() {
        asr.unload();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeAsrWarmup(
    mut env: JNIEnv,
    _class: JClass,
    model_dir: JString,
    lang_code: JString,
) -> jstring {
    let dir: String = match env.get_string(&model_dir) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "ERR|Invalid modelDir"),
    };
    let lang: String = match env.get_string(&lang_code) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "ERR|Invalid langCode"),
    };
    let pack = tinyasr_pack_for_lang(&lang);
    let resp = match asr_engine().lock() {
        Ok(mut asr) => match asr.warmup(Path::new(&dir), pack) {
            Ok(()) => "OK".to_string(),
            Err(e) => format!("ERR|{e}"),
        },
        Err(_) => "ERR|ASR lock poisoned".to_string(),
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeAsrStart(
    mut env: JNIEnv,
    _class: JClass,
    model_dir: JString,
    lang_code: JString,
) -> jstring {
    let dir: String = match env.get_string(&model_dir) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "ERR|Invalid modelDir"),
    };
    let lang: String = match env.get_string(&lang_code) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "ERR|Invalid langCode"),
    };
    let pack = tinyasr_pack_for_lang(&lang);
    let resp = match asr_engine().lock() {
        Ok(mut asr) => match asr.start_session(Path::new(&dir), pack, &lang) {
            Ok(()) => "OK".to_string(),
            Err(e) => format!("ERR|{e}"),
        },
        Err(_) => "ERR|ASR lock poisoned".to_string(),
    };
    to_jstring(&mut env, &resp)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeAsrPushPcm(
    mut env: JNIEnv,
    _class: JClass,
    samples: JShortArray,
    count: jint,
) -> jstring {
    let n = count.max(0) as usize;
    if n == 0 {
        return to_jstring(&mut env, "");
    }
    let mut scratch = match asr_pcm_scratch().lock() {
        Ok(g) => g,
        Err(_) => return to_jstring(&mut env, ""),
    };
    if scratch.len() < n {
        scratch.resize(n, 0);
    }
    if env
        .get_short_array_region(&samples, 0, &mut scratch[..n])
        .is_err()
    {
        return to_jstring(&mut env, "");
    }
    let text = match asr_engine().lock() {
        Ok(mut asr) => asr.push_pcm_i16(&scratch[..n]).unwrap_or_default(),
        Err(_) => String::new(),
    };
    to_jstring(&mut env, &text)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeAsrFinish(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let text = match asr_engine().lock() {
        Ok(mut asr) => asr.finish_session(),
        Err(_) => String::new(),
    };
    to_jstring(&mut env, &text)
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeAsrCancel(
    _env: JNIEnv,
    _class: JClass,
) {
    if let Ok(mut asr) = asr_engine().lock() {
        asr.cancel_session();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_softkey_ime_RustBridge_nativeAsrUnload(
    _env: JNIEnv,
    _class: JClass,
) {
    if let Ok(mut asr) = asr_engine().lock() {
        asr.unload();
    }
}
