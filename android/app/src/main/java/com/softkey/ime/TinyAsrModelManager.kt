package com.softkey.ime

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Manages 100% offline TinyASR INT4 model packs (`TelegramMessenger/TinyASR`).
 * - `silero_vad.onnx` and `vi.tzf` (Tiếng Việt) are bundled in APK assets and extracted once to filesDir.
 * - Extra language packs (en, ja, ko, zh, fr, de, es, th) can be downloaded once from Settings
 *   and then run 100% offline forever without Google services.
 */
object TinyAsrModelManager {
    private const val HF_BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/"
    private const val VAD_FILE = "silero_vad.onnx"

    data class PackInfo(
        val packFile: String,
        val sizeMb: Int,
        val bundledInApk: Boolean,
    )

    fun packForLang(code: String): PackInfo = when (code) {
        "vi" -> PackInfo("vi.tzf", 35, bundledInApk = true)
        "en", "es" -> PackInfo("en-es-it-pt.tzf", 30, bundledInApk = false)
        "ja" -> PackInfo("ja.tzf", 36, bundledInApk = false)
        "ko" -> PackInfo("ko.tzf", 36, bundledInApk = false)
        "zh" -> PackInfo("zh.tzf", 35, bundledInApk = false)
        "fr", "de" -> PackInfo("fr-de.tzf", 30, bundledInApk = false)
        "th" -> PackInfo("th-lo.tzf", 35, bundledInApk = false)
        else -> PackInfo("vi.tzf", 35, bundledInApk = true)
    }

    fun modelDir(context: Context): File =
        File(context.applicationContext.filesDir, "tinyasr").apply { mkdirs() }

    /** True if the language can run 100% offline right now (either extracted on disk or bundled in APK). */
    fun isLanguageAvailableOffline(context: Context, langCode: String): Boolean {
        val pack = packForLang(langCode)
        if (pack.bundledInApk) return true
        val file = File(modelDir(context), pack.packFile)
        return file.exists() && file.length() > 1_000_000L
    }

    /** Ensure Silero VAD and the target language's `.tzf` model exist uncompressed in filesDir. */
    @Synchronized
    fun ensureReadyForLang(context: Context, langCode: String): Result<File> {
        val dir = modelDir(context)
        val vadTarget = File(dir, VAD_FILE)
        if (!vadTarget.exists() || vadTarget.length() < 100_000L) {
            try {
                extractBundledAsset(context, VAD_FILE, vadTarget)
            } catch (e: Throwable) {
                return Result.failure(IllegalStateException("Không chuẩn bị được dữ liệu nhận diện giọng nói: ${e.message}", e))
            }
        }

        val pack = packForLang(langCode)
        val modelTarget = File(dir, pack.packFile)
        if (!modelTarget.exists() || modelTarget.length() < 1_000_000L) {
            if (pack.bundledInApk) {
                try {
                    extractBundledAsset(context, pack.packFile, modelTarget)
                } catch (e: Throwable) {
                    return Result.failure(IllegalStateException("Không chuẩn bị được gói ngôn ngữ: ${e.message}", e))
                }
            } else {
                return Result.failure(IllegalStateException("MISSING_MODEL:${pack.packFile}"))
            }
        }
        return Result.success(dir)
    }

    /** Download a language pack `.tzf.gz` once from Hugging Face and gunzip directly to filesDir. */
    fun downloadPack(
        context: Context,
        langCode: String,
        onProgress: (percent: Int) -> Unit,
    ): Result<File> {
        val dir = modelDir(context)
        val pack = packForLang(langCode)
        val target = File(dir, pack.packFile)
        val tmp = File(dir, "${pack.packFile}.tmp")
        val gzTmp = File(dir, "${pack.packFile}.gz.tmp")
        val urlStr = "$HF_BASE${pack.packFile}.gz"

        return try {
            var conn = openConnectionFollowingRedirects(urlStr)
            val total = conn.contentLengthLong
            BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                FileOutputStream(gzTmp).use { out ->
                    val buf = ByteArray(32 * 1024)
                    var downloaded = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        if (total > 0) {
                            val pct = ((downloaded * 90) / total).toInt().coerceIn(0, 90)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            conn.disconnect()

            onProgress(92)
            GZIPInputStream(BufferedInputStream(gzTmp.inputStream(), 32 * 1024)).use { gz ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = gz.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            gzTmp.delete()
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                throw IllegalStateException("Không thể lưu file model ${pack.packFile}")
            }
            onProgress(100)
            Result.success(target)
        } catch (e: Throwable) {
            gzTmp.delete()
            tmp.delete()
            Result.failure(e)
        }
    }

    /**
     * Extract a bundled TinyASR asset.
     * Note: Android AAPT2 automatically gunzips `.gz` assets and strips the `.gz` suffix when packaging APKs,
     * so we check the plain filename first (`tinyasr/<name>`) and fall back to `tinyasr/<name>.gz`.
     */
    private fun extractBundledAsset(context: Context, fileName: String, target: File) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        val assets = context.applicationContext.assets
        val plainPath = "tinyasr/$fileName"
        val gzPath = "tinyasr/$fileName.gz"

        val openedPlain = try {
            assets.open(plainPath)
        } catch (_: Throwable) {
            null
        }

        if (openedPlain != null) {
            openedPlain.use { raw ->
                BufferedInputStream(raw, 256 * 1024).use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
        } else {
            assets.open(gzPath).use { raw ->
                GZIPInputStream(BufferedInputStream(raw, 64 * 1024)).use { gz ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = gz.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
        }

        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IllegalStateException("Không thể lưu ${target.name}")
        }
    }

    private fun openConnectionFollowingRedirects(startUrl: String): HttpURLConnection {
        var current = startUrl
        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "SoftKey-IME/0.1 (TinyASR Offline)")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect rỗng (HTTP $code)")
                current = URL(URL(current), loc).toString()
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("Lỗi tải model (HTTP $code)")
            }
        }
        throw IllegalStateException("Quá nhiều lần chuyển hướng khi tải model")
    }
}
