package com.softkey.ime

object RustBridge {
    init {
        System.loadLibrary("softkey_android")
    }

    external fun nativeCreate(): Long
    external fun nativeDestroy(ptr: Long)
    external fun nativeSetContext(ptr: Long, ctxCode: Int)
    external fun nativeSetInputMethod(ptr: Long, methodCode: Int)
    external fun nativeCycleInputMethod(ptr: Long): String
    external fun nativeSetConfigFlags(
        ptr: Long,
        autocorrect: Boolean,
        suggestions: Boolean,
        macros: Boolean,
        quickPaste: Boolean,
    )
    external fun nativeOnKeyChar(ptr: Long, ch: String): String
    external fun nativeOnSpace(ptr: Long): String
    external fun nativeOnBackspace(ptr: Long): String
    external fun nativeOnEnter(ptr: Long): String
    external fun nativeGetSuggestions(ptr: Long): String
    external fun nativeApplySuggestion(ptr: Long, word: String): String
    external fun nativePushClipboard(ptr: Long, text: String, isSensitive: Boolean): Boolean
    external fun nativeGetQuickPaste(ptr: Long): String
    external fun nativeSwitchNextVoiceLang(ptr: Long): String
    external fun nativeSetVoiceLangReady(ptr: Long, code: String, ready: Boolean): Boolean
    external fun nativeSelectVoiceLang(ptr: Long, code: String): Boolean
    external fun nativeGetVoiceInfo(ptr: Long): String
    external fun nativeToggleVoice(ptr: Long): String
    external fun nativeClearPrivacyData(ptr: Long)

    // Real 100% offline TinyASR streaming JNI bridge
    external fun nativeAsrWarmup(modelDir: String, langCode: String): String
    external fun nativeAsrStart(modelDir: String, langCode: String): String
    external fun nativeAsrPushPcm(samples: ShortArray, count: Int): String
    external fun nativeAsrFinish(): String
    external fun nativeAsrCancel()
    external fun nativeAsrUnload()
}
