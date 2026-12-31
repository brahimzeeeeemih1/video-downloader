package com.brahim.videodownloader

import android.content.Context
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Consts {
    const val MAX_DURATION_SEC = 30 * 60
    val ALLOWED_HOSTS = listOf(
        "youtube.com", "youtu.be", "tiktok.com", "instagram.com",
        "facebook.com", "fb.watch", "bilibili.com", "b23.tv"
    )
}

/** يستخرج أول رابط http(s) من نص مشاركة. */
fun extractUrlFromText(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val m = Regex("""https?://[^\s<>"']+""").find(text) ?: return null
    return m.value.trimEnd('.', ',', ')', ']', '»')
}

fun hostOf(url: String): String? = try {
    URI(url.trim()).host?.lowercase()?.trimEnd('.')
} catch (e: Exception) {
    null
}

fun isSupportedUrl(url: String): Boolean {
    val host = hostOf(url) ?: return false
    return Consts.ALLOWED_HOSTS.any { host == it || host.endsWith(".$it") }
}

fun platformName(url: String): String {
    val host = hostOf(url) ?: return "منصة"
    return when {
        host.contains("youtube") || host.contains("youtu.be") -> "YouTube"
        host.contains("tiktok") -> "TikTok"
        host.contains("instagram") -> "Instagram"
        host.contains("facebook") || host.contains("fb.watch") -> "Facebook"
        host.contains("bilibili") || host.contains("b23.tv") -> "Bilibili"
        else -> "منصة"
    }
}

/** يرجع رسالة خطأ عربية أو null إن كان الرابط مقبولا. */
fun validateUrl(raw: String): String? {
    val url = raw.trim()
    if (url.isEmpty()) return "الصق رابط الفيديو أولا."
    val uri = try {
        URI(url)
    } catch (e: Exception) {
        return "الرابط غير صالح. الصق رابط فيديو كامل يبدأ بـ https://"
    }
    if ((uri.scheme != "http" && uri.scheme != "https") || uri.host.isNullOrEmpty()) {
        return "الرابط غير صالح. الصق رابط فيديو كامل يبدأ بـ https://"
    }
    if (uri.userInfo != null) return "الرابط غير مقبول."
    if (!isSupportedUrl(url)) {
        return "هذه المنصة غير مدعومة. الروابط المدعومة: YouTube وTikTok وInstagram وFacebook وBilibili فقط."
    }
    return null
}

/**
 * نفس منطق map_ytdlp_error في الموقع (main.py)، وفحص حظر الروبوت أولا،
 * مع تكييف الصياغة للهاتف بدل السيرفر.
 */
fun mapYtdlpError(raw: String): String {
    val s = raw.lowercase()
    if (listOf("not a bot", "sign in to confirm", "confirm you’re not a bot", "confirm you're not a bot")
            .any { it in s }
    ) {
        return "المنصة طلبت تأكيد «ماشي روبوت». جرّب تحديث yt-dlp من قائمة النقاط في الأعلى، أو عاود بعد شوية."
    }
    if (listOf(
            "requested format is not available", "format is not available",
            "no suitable formats", "no video formats found"
        ).any { it in s }
    ) {
        return "المنصة ما وفرتش صيغة فيديو قابلة للتحميل لهذا الرابط بالجودة المطلوبة. جرّب جودة أخرى، وحدّث yt-dlp من قائمة النقاط في الأعلى إن تكرر."
    }
    // اسم Bilibili وحدو ما يكفيش: يظهر في كل أخطاء مستخرجها،
    // حتى خطأ الصيغة، فكان يحوّلها كامل لرسالة دخول/منطقة مضللة.
    if ("412" in s || "precondition failed" in s || "-352" in s) {
        return "Bilibili رفض هذا الفيديو: ممكن يحتاج تسجيل دخول أو متاح في منطقة معينة برك. التطبيق يخدم الروابط العمومية بلا حساب."
    }
    if (listOf("copyright", "blocked in your country", "geo", "not available in your country")
            .any { it in s }
    ) {
        return "الفيديو محظور في بلدك بسبب الحقوق أو المنطقة."
    }
    if (listOf(
            "sign in", "login required", "log in", "cookies", "private video",
            "this video is private", "age-restricted", "confirm your age",
            "login", "authentication"
        ).any { it in s }
    ) {
        return "هذا الفيديو خاص أو يحتاج تسجيل دخول، والتطبيق يخدم الروابط العمومية فقط."
    }
    if (listOf("403", "forbidden", "blocked", "too many requests", "429", "rate-limit", "rate limit")
            .any { it in s }
    ) {
        return "المنصة حظرت الطلب مؤقتا. جرّب بعد شوية، وحدّث yt-dlp من التطبيق إن تكرر."
    }
    if (listOf("unavailable", "removed", "deleted", "does not exist", "not found", "404")
            .any { it in s }
    ) {
        return "الفيديو غير متاح: ممكن تحذف أو الرابط غلط."
    }
    if ("max-filesize" in s || "larger than" in s || "file is larger" in s) {
        return "الملف كبير جدا. الحد الأقصى 500MB، جرّب جودة أقل."
    }
    if ("unsupported url" in s || "no video" in s) {
        return "هذا الرابط لا يحتوي فيديو قابلا للتحميل."
    }
    if ("timed out" in s || "timeout" in s || "unable to download" in s || "network" in s) {
        return "مشكلة اتصال بالمنصة. تأكد من الإنترنت وجرّب مرة أخرى."
    }
    return "تعذّر جلب الفيديو من هذا الرابط. تأكد أنه عمومي وجرّب مرة أخرى."
}

fun safeFilename(title: String, ext: String): String {
    var name = title.replace(Regex("""[^\p{L}\p{N}\s\-_]"""), " ").trim()
    name = name.replace(Regex("""\s+"""), "-").take(80).trim('-')
    if (name.isEmpty()) name = "video"
    return "$name.$ext"
}

fun formatDuration(sec: Long): String {
    if (sec <= 0) return "—"
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> String.format(Locale.US, "%d KB", bytes / 1024)
    else -> "$bytes B"
}

fun formatDate(millis: Long): String =
    SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(millis))

/**
 * سجل تشخيص آخر محاولة: آخر سطور مخرجات yt-dlp، محفوظ في ملف
 * ليرسله براهيم إن فشل شيء على هاتفه.
 */
object DiagnosticLog {
    private const val MAX_LINES = 200
    private val lines = ArrayDeque<String>()
    private val onceKeys = mutableSetOf<String>()
    @Volatile
    var header: String = ""

    @Synchronized
    fun start(headerText: String) {
        lines.clear()
        onceKeys.clear()
        header = headerText
        add(headerText)
    }

    @Synchronized
    fun add(line: String?) {
        if (line.isNullOrBlank()) return
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        for (part in line.lines()) {
            if (part.isBlank()) continue
            lines.addLast("[$stamp] $part")
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    /** تسجيل مرة واحدة لكل مفتاح، حتى لا تُغرق الأخطاء المتكررة السجل. */
    @Synchronized
    fun addOnce(key: String, line: String?) {
        if (onceKeys.add(key)) add(line)
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    @Synchronized
    fun isEmpty(): Boolean = lines.isEmpty()

    fun save(context: Context) {
        try {
            File(context.filesDir, "last-diagnostic-log.txt").writeText(text())
        } catch (e: Exception) {
            // السجل مساعد فقط، لا نعطّل التطبيق بسببه؛ نسجّل في الذاكرة
            // حتى يظهر فشل الحفظ نفسه عند مشاركة السجل.
            addOnce("diagnostic-save", "تعذّر حفظ سجل التشخيص في ملف: ${e.message}")
        }
    }

    fun load(context: Context): String {
        val inMemory = text()
        if (inMemory.isNotBlank()) return inMemory
        return try {
            File(context.filesDir, "last-diagnostic-log.txt").readText()
        } catch (e: Exception) {
            addOnce("diagnostic-load", "تعذّر قراءة سجل التشخيص المحفوظ: ${e.message}")
            ""
        }
    }
}
