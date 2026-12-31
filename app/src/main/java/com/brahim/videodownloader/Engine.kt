package com.brahim.videodownloader

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * تهيئة محرك yt-dlp + ffmpeg مرة واحدة في الخلفية،
 * مع محاولة تحديث yt-dlp غير معيقة عند أول تشغيل.
 */
object Engine {
    private val mutex = Mutex()
    @Volatile
    private var initialized = false

    fun warmUp(context: Context, scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            try {
                ensureInit(context)
                // تحديث خلفي عند أول تشغيل فقط، بلا تعطيل الواجهة
                val prefs = context.getSharedPreferences("engine", Context.MODE_PRIVATE)
                if (!prefs.getBoolean("first_update_done", false)) {
                    try {
                        val status = YoutubeDL.getInstance()
                            .updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
                        DiagnosticLog.add("تحديث yt-dlp عند أول تشغيل: $status")
                        prefs.edit().putBoolean("first_update_done", true).apply()
                    } catch (e: Exception) {
                        DiagnosticLog.add("تعذّر تحديث yt-dlp عند أول تشغيل: ${e.message}")
                    }
                    refreshVersion(context)
                }
            } catch (e: Exception) {
                ExtractionState.engineMessage.value =
                    "تعذّر تحضير المحرك: ${e.message ?: "خطأ غير معروف"}"
                DiagnosticLog.add("فشل تهيئة المحرك: ${e.stackTraceToString()}")
            }
        }
    }

    suspend fun ensureInit(context: Context) {
        if (initialized) return
        mutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                ExtractionState.engineMessage.value =
                    "جارٍ تحضير المحرك… أول تشغيل يفك ملفات كبيرة ويقدر يطوّل شوية."
                YoutubeDL.getInstance().init(context.applicationContext)
                FFmpeg.getInstance().init(context.applicationContext)
                initialized = true
                ExtractionState.engineReady.value = true
                ExtractionState.engineMessage.value = "المحرك جاهز."
                refreshVersion(context)
            }
        }
    }

    private fun refreshVersion(context: Context) {
        try {
            ExtractionState.ytDlpVersion.value =
                YoutubeDL.getInstance().versionName(context.applicationContext)
                    ?: YoutubeDL.getInstance().version(context.applicationContext)
        } catch (e: Exception) {
            // النسخة معلومة عرض فقط، لكن فشل قراءتها قد يدل على مشكلة محرك
            DiagnosticLog.addOnce(
                "ytdlp-version",
                "تعذّر قراءة نسخة yt-dlp: ${e.message}"
            )
        }
    }

    /** تحديث يدوي من زر في الواجهة. يرجع رسالة عربية للنتيجة. */
    suspend fun updateNow(context: Context): String = withContext(Dispatchers.IO) {
        ensureInit(context)
        try {
            val status = YoutubeDL.getInstance()
                .updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            refreshVersion(context)
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "تحدّث yt-dlp إلى آخر نسخة مستقرة."
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "yt-dlp عندك في آخر نسخة مستقرة أصلا."
                null -> "انتهى التحديث."
            }
        } catch (e: Exception) {
            "تعذّر التحديث: ${e.message ?: "خطأ غير معروف"}"
        }
    }
}
