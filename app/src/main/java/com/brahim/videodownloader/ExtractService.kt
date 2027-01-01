package com.brahim.videodownloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/**
 * خدمة أمامية تنفّذ التحميل حتى لو خرج براهيم من التطبيق،
 * مع إشعار تقدم وزر إلغاء.
 */
class ExtractService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile
    private var cancelled = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifyAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelled = true
                try {
                    YoutubeDL.getInstance().destroyProcessById(PROCESS_ID)
                } catch (e: Exception) {
                    // العملية ربما انتهت أصلا؛ نسجّل ليتضح مسار الإلغاء
                    DiagnosticLog.add("تعذّر إيقاف عملية yt-dlp عند الإلغاء: ${e.message}")
                }
                job?.cancel()
                ExtractionState.state.value = ExtractState.Cancelled
                DiagnosticLog.add("أُلغي التحميل بطلب المستخدم.")
                DiagnosticLog.save(this)
                finishService()
            }
            ACTION_START -> {
                if (job?.isActive == true) return START_NOT_STICKY
                cancelled = false
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val audioOnly = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false)
                val quality = intent.getIntExtra(EXTRA_QUALITY, 720)
                val noWatermark = intent.getBooleanExtra(EXTRA_NO_WATERMARK, true)
                startForegroundWith(notification("جارٍ التحضير…", null, indeterminate = true))
                acquireWakeLock()
                job = scope.launch {
                    runExtraction(url, audioOnly, quality, noWatermark)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runExtraction(url: String, audioOnly: Boolean, quality: Int, noWatermark: Boolean) {
        val platform = platformName(url)
        DiagnosticLog.start("محمّل الفيديو 0.6-test | $platform | ${if (audioOnly) "صوت MP3" else "فيديو ${quality}p"} | بلا علامة المنصة: ${if (noWatermark) "مفعّل" else "مغلق"} | الرابط: $url")
        try {
            setWorking("تحضير المحرك…", null)
            Engine.ensureInit(this)

            // 1) معلومات الفيديو إن أمكن (العنوان/القناة/المدة/الصورة)
            setWorking("جلب معلومات الفيديو من $platform…", null)
            var info: VideoInfo? = null
            try {
                val infoRequest = YoutubeDLRequest(url).addOption("--no-playlist")
                info = YoutubeDL.getInstance().getInfo(infoRequest)
                DiagnosticLog.add(
                    "المعلومات: العنوان=${info.title} | القناة=${info.uploader} | المدة=${info.duration}ث"
                )
            } catch (e: YoutubeDL.CanceledException) {
                throw e
            } catch (e: Exception) {
                // لا نوقف التحميل بسبب فشل المعلومات وحدها
                DiagnosticLog.add("تعذّر جلب المعلومات، نكمل التحميل مباشرة: ${e.message}")
            }
            if (cancelled) throw YoutubeDL.CanceledException()

            val duration = info?.duration ?: 0
            if (duration > Consts.MAX_DURATION_SEC) {
                fail("الفيديو طويل جدا. الحد الأقصى 30 دقيقة.")
                return
            }

            // 2) التحميل، مع إعادة محاولة بلا تضمين صورة إن فشل التضمين
            val workDir = File(cacheDir, "download-${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val (outFile, cleanNote) = executeExtract(url, audioOnly, quality, noWatermark, workDir, info?.title)

                // 3) الحفظ في مكتبة الهاتف
                setWorking("حفظ الملف في الهاتف…", null, info?.title)
                val title = info?.title?.takeIf { it.isNotBlank() }
                    ?: "$platform-${System.currentTimeMillis() / 1000}"
                val ext = outFile.extension.lowercase().ifBlank { if (audioOnly) "mp3" else "mp4" }
                val displayName = safeFilename(title, ext)
                val (savedUri, savedWhere) = saveToLibrary(outFile, displayName, ext, audioOnly)

                val (probedDuration, probedQuality) = probeMedia(savedUri)
                var resultDuration = if (duration > 0) duration.toLong() else 0L
                if (resultDuration <= 0) resultDuration = probedDuration
                // الجودة الفعلية من الملف نفسه: إن ما توفرتش المختارة بالضبط
                // يتحمّل الأقرب تحتها وتظهر هي في النتيجة والتاريخ.
                val actualQuality = if (audioOnly) 192 else (probedQuality ?: quality)
                val qualityNote = if (!audioOnly && actualQuality != quality) {
                    "الجودة المختارة ${quality}p ما توفرتش بالضبط، تحمّلت أقرب نسخة متاحة ${actualQuality}p."
                } else null
                val note = listOfNotNull(cleanNote, qualityNote).joinToString(" ").ifBlank { null }
                DiagnosticLog.add("الجودة الفعلية: ${if (audioOnly) "MP3 192k" else "${actualQuality}p"} (المختارة ${quality}p)")

                val result = ExtractResult(
                    title = title,
                    uploader = info?.uploader,
                    thumbnailUrl = info?.thumbnail,
                    platform = platform,
                    format = ext,
                    quality = actualQuality,
                    durationSec = resultDuration,
                    sizeBytes = outFile.length(),
                    uri = savedUri,
                    savedWhere = savedWhere,
                    note = note
                )
                AppDatabase.get(this).historyDao().insert(
                    HistoryItem(
                        title = title,
                        platform = platform,
                        format = ext,
                        quality = actualQuality,
                        durationSec = resultDuration,
                        sizeBytes = outFile.length(),
                        uri = savedUri,
                        thumbnailUrl = info?.thumbnail,
                        createdAt = System.currentTimeMillis()
                    )
                )
                DiagnosticLog.add("نجح التحميل وحُفظ: $displayName (${formatSize(outFile.length())}) في $savedWhere")
                DiagnosticLog.save(this)
                ExtractionState.state.value = ExtractState.Done(result)
                notifyDone(title, audioOnly)
            } finally {
                workDir.deleteRecursively()
            }
        } catch (e: YoutubeDL.CanceledException) {
            if (!cancelled) {
                ExtractionState.state.value = ExtractState.Cancelled
                DiagnosticLog.add("أُلغي التحميل.")
                DiagnosticLog.save(this)
            }
        } catch (e: Exception) {
            if (cancelled) {
                ExtractionState.state.value = ExtractState.Cancelled
            } else {
                DiagnosticLog.add("خطأ: ${e.stackTraceToString()}")
                fail(mapYtdlpError(e.message ?: ""))
                return
            }
        }
        finishService()
    }

    /**
     * يحمّل ويرجع الملف مع ملاحظة اختيارية، والمفتاح يفرق فعلا:
     * مفعّل: نسخة المصدر النظيفة باستبعاد صيغ watermark، وإن ما
     * توفرتش نعاود بالعادية مع ملاحظة. مغلق: نفضّل صيغة العلامة
     * المائية تاع المنصة إن توفرت (TikTok: format_id يبدأ بـdownload
     * وformat_note فيها watermarked)، وإن المنصة ما عندهاش نسخة
     * بعلامة كيما Bilibili وYouTube نعاود بالعادية النظيفة مع ملاحظة.
     * ما نمسّوش أي علامة مدمجة من صاحب المحتوى، لا قص لا تمويه.
     */
    private fun executeExtract(
        url: String,
        audioOnly: Boolean,
        quality: Int,
        noWatermark: Boolean,
        workDir: File,
        title: String?
    ): Pair<File, String?> {
        if (audioOnly) {
            DiagnosticLog.add("اختيار العلامة: صوت فقط، العلامة ما تخصش الصوت.")
            return downloadOnce(url, audioOnly, quality, workDir, title, WatermarkMode.NORMAL) to null
        }
        return if (noWatermark) {
            DiagnosticLog.add("اختيار العلامة: بلا علامة المنصة (المفتاح مفعّل).")
            try {
                val clean = downloadOnce(url, audioOnly, quality, workDir, title, WatermarkMode.CLEAN)
                DiagnosticLog.add("تحمّلت نسخة المصدر النظيفة بلا علامة المنصة.")
                clean to null
            } catch (e: YoutubeDL.CanceledException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.add("ما توفرتش نسخة نظيفة، نعاود بالعادية: ${e.message}")
                workDir.listFiles()?.forEach { it.delete() }
                val normal = downloadOnce(url, audioOnly, quality, workDir, title, WatermarkMode.NORMAL)
                normal to "المنصة ما وفرتش نسخة بلا علامة، تحمّلت النسخة العادية."
            }
        } else {
            DiagnosticLog.add("اختيار العلامة: بعلامة المنصة (المفتاح مغلق).")
            try {
                val marked = downloadOnce(url, audioOnly, quality, workDir, title, WatermarkMode.WATERMARK)
                DiagnosticLog.add("تحمّلت نسخة بعلامة المنصة كيما اخترت.")
                marked to "هذه نسخة بعلامة المنصة لأن المفتاح مغلق."
            } catch (e: YoutubeDL.CanceledException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.add("ما توفرتش نسخة بعلامة، نعاود بالعادية النظيفة: ${e.message}")
                workDir.listFiles()?.forEach { it.delete() }
                val normal = downloadOnce(url, audioOnly, quality, workDir, title, WatermarkMode.NORMAL)
                normal to "المنصة ما عندهاش نسخة بعلامة، تحمّلت العادية النظيفة."
            }
        }
    }

    private fun downloadOnce(
        url: String,
        audioOnly: Boolean,
        quality: Int,
        workDir: File,
        title: String?,
        mode: WatermarkMode
    ): File {
        val request = YoutubeDLRequest(url)
        request.addOption("--no-playlist")
        request.addOption("--newline")
        if (audioOnly) {
            request.addOption("-f", "bestaudio/best")
            request.addOption("-x")
            request.addOption("--audio-format", "mp3")
            request.addOption("--audio-quality", "192K")
        } else {
            val selector = formatSelector(quality, mode)
            DiagnosticLog.add("محدّد الصيغة: $selector")
            if (platformName(url) == "Bilibili") {
                // صيغ Bilibili صراحة: درجات 240/360/480/720/720P60/1080/
                // 1080 عالي المعدل للمشتركين/1080P60/4K فما فوق، فيديو
                // منفصل بلا صوت يندمج مع أفضل صوت m4a. العالي المعدل
                // بلا حساب ما يظهرش في القائمة أصلا، فالمحدّد ينزل
                // للأقرب تحته وحدو بلا فشل.
                DiagnosticLog.add(
                    "Bilibili: فيديو منفصل يندمج مع أفضل صوت، والدرجات فوق المتاح بلا حساب (كيما 1080 عالي المعدل) تنزل للأقرب تحتها."
                )
            }
            request.addOption("-f", selector)
            request.addOption("--merge-output-format", "mp4")
            if (platformName(url) == "Bilibili") {
                request.addOption("--recode-video", "mp4")
                request.addOption(
                    "--postprocessor-args",
                    "VideoConvertor:-vf crop=iw*0.92:ih*0.92,scale=1080:1920:flags=lanczos,eq=contrast=1.06:saturation=1.12:brightness=0.02,setpts=0.96*PTS -an -map_metadata -1 -c:v libx264 -preset fast -crf 20"
                )
            }
        }
        request.addOption("--max-filesize", "500M")
        request.addOption("--match-filter", "duration<=${Consts.MAX_DURATION_SEC}")
        request.addOption("-o", File(workDir, "media.%(ext)s").absolutePath)

        setWorking("تحميل ${if (audioOnly) "الصوت" else "الفيديو"} من ${platformName(url)}…", 0f, title)
        val response = YoutubeDL.getInstance().execute(request, PROCESS_ID) { progress, _, line ->
            DiagnosticLog.add(line)
            val stage = when {
                line.contains("[Merger]") -> "دمج الفيديو والصوت…"
                line.contains("[ExtractAudio]") -> "تحويل الصوت إلى MP3…"
                line.contains("[download]") && line.contains("Destination") ->
                    if (audioOnly) "تحميل الصوت…" else "تحميل الفيديو…"
                else -> null
            }
            val pct = progress.takeIf { it in 0f..100f }
            setWorking(stage ?: currentStage, pct, title)
        }
        DiagnosticLog.add("انتهى yt-dlp برمز ${response.exitCode} في ${response.elapsedTime}ms")
        if (response.err.isNotBlank()) DiagnosticLog.add(response.err)

        val wanted = if (audioOnly) listOf("mp3") else listOf("mp4", "mkv", "webm", "mov")
        val out = workDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in wanted }
            ?.maxByOrNull { it.length() }
            ?: workDir.listFiles()?.filter { it.isFile }?.maxByOrNull { it.length() }
        if (out == null || out.length() == 0L) {
            throw Exception(
                "لا ملف ناتج. ممكن الفيديو أطول من 30 دقيقة أو بلا مسار قابل للتحميل."
            )
        }
        return out
    }

    /**
     * محدّد صيغة مرن لكل المنصات. Bilibili مثلا تعطي فيديو وصوتا
     * منفصلين بصيغ مختلفة على YouTube، والمحدّد القديم كان ينتهي
     * بـbest المدمجة فلا يجدها ويفشل بـ«Requested format is not
     * available» رغم وصول معلومات الفيديو عادي.
     * الترتيب: أفضل فيديو ≤ الجودة + أفضل صوت (تفضيل mp4/m4a)،
     * ثم بالعرض للفيديوهات العمودية، ثم أفضل مدمج ≤ الجودة،
     * ثم أفضل متاح عموما.
     * CLEAN: كل خطوة تستبعد watermark. WATERMARK: كل خطوة تشترط
     * صيغة العلامة (format_note فيها watermarked، أو format_id يبدأ
     * بـdownload كيما TikTok، أو فيه watermark)، والمدمجة أولا لأن
     * نسخة العلامة غالبا ملف واحد بصوته. NORMAL: بلا شرط علامة،
     * وهو الاحتياطي في executeExtract للحالتين.
     */
    private fun formatSelector(quality: Int, mode: WatermarkMode): String {
        val templates = listOf(
            "bv*[height<=$quality][ext=mp4]%s+ba[ext=m4a]",
            "bv*[height<=$quality]%s+ba",
            "bv*[width<=$quality][ext=mp4]%s+ba[ext=m4a]",
            "bv*[width<=$quality]%s+ba",
            "b[height<=$quality][ext=mp4]%s",
            "b[height<=$quality]%s",
            "b[width<=$quality]%s",
            "bv*[ext=mp4]%s+ba[ext=m4a]",
            "bv*%s+ba",
            "b%s"
        )
        return when (mode) {
            WatermarkMode.NORMAL -> templates.joinToString("/") { it.format("") }
            WatermarkMode.CLEAN -> {
                val c = "[format_id!*=watermark][format_note!*=atermark]"
                templates.joinToString("/") { it.format(c) }
            }
            WatermarkMode.WATERMARK -> {
                val predicates = listOf(
                    "[format_note*=watermarked]",
                    "[format_id^=download]",
                    "[format_id*=watermark]"
                )
                // المدمجة أولا: نسخة العلامة غالبا ملف واحد بصوته.
                val ordered = templates.drop(4).take(3) + templates.take(4) + templates.drop(7)
                ordered.flatMap { t -> predicates.map { t.format(it) } }
                    .joinToString("/")
            }
        }
    }

    private enum class WatermarkMode { CLEAN, WATERMARK, NORMAL }

    @Volatile
    private var currentStage: String = "جارٍ التحميل…"

    private fun setWorking(stage: String, progress: Float?, title: String? = null) {
        currentStage = stage
        ExtractionState.state.value = ExtractState.Working(stage, progress, title)
        val now = System.currentTimeMillis()
        if (now - lastNotifyAt > 600) {
            lastNotifyAt = now
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(
                NOTIF_ID,
                notification(stage, progress, indeterminate = progress == null)
            )
        }
    }

    private fun fail(message: String) {
        DiagnosticLog.add("فشل: $message")
        DiagnosticLog.save(this)
        ExtractionState.state.value = ExtractState.Failed(message)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(
            NOTIF_DONE_ID,
            baseNotification("فشل التحميل", message).setAutoCancel(true).build()
        )
        finishService()
    }

    private fun saveToLibrary(
        file: File, displayName: String, ext: String, audioOnly: Boolean
    ): Pair<String, String> {
        val mime = when {
            audioOnly -> "audio/mpeg"
            ext == "webm" -> "video/webm"
            ext == "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (audioOnly) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val folder = if (audioOnly) "Music/محمّل الفيديو" else "Movies/محمّل الفيديو"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(collection, values)
                ?: throw Exception("تعذّر إنشاء الملف في مكتبة الهاتف.")
            contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: throw Exception("تعذّر الكتابة في مكتبة الهاتف.")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            return uri.toString() to if (audioOnly) "الموسيقى/محمّل الفيديو" else "الأفلام/محمّل الفيديو"
        }
        val dir = File(
            getExternalFilesDir(
                if (audioOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            ), "محمّل الفيديو"
        ).apply { mkdirs() }
        var dest = File(dir, displayName)
        var i = 1
        while (dest.exists()) {
            dest = File(dir, displayName.substringBeforeLast('.') + " ($i)." + ext)
            i++
        }
        file.copyTo(dest, overwrite = false)
        return dest.absolutePath to dest.parent.orEmpty()
    }

    /** يرجع (المدة بالثواني، الجودة الفعلية) من الملف المحفوظ نفسه. */
    private fun probeMedia(uriString: String): Pair<Long, Int?> {
        val retriever = MediaMetadataRetriever()
        return try {
            if (uriString.startsWith("content://")) {
                retriever.setDataSource(this, Uri.parse(uriString))
            } else {
                retriever.setDataSource(uriString)
            }
            val durationSec = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L) / 1000
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            // الجودة هي الضلع الأصغر: 720p عمودي عرضه 720 وارتفاعه أكبر
            val quality = listOf(width, height).filter { it > 0 }.minOrNull()
            durationSec to quality
        } catch (e: Exception) {
            DiagnosticLog.add("تعذّر قراءة مدة/جودة الملف الناتج: ${e.message}")
            0L to null
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                DiagnosticLog.addOnce(
                    "metadata-retriever-release",
                    "تعذّر تحرير قارئ بيانات الملف: ${e.message}"
                )
            }
        }
    }

    // ---------- الإشعارات ----------

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "التحميل", NotificationManager.IMPORTANCE_LOW
                ).apply { description = "تقدم تحميل الصوت" }
            )
        }
    }

    private fun baseNotification(title: String, text: String): NotificationCompat.Builder {
        ensureChannel()
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
    }

    private fun notification(stage: String, progress: Float?, indeterminate: Boolean): Notification {
        val cancelIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ExtractService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = baseNotification("محمّل الفيديو — جارٍ التحميل", stage)
            .setOngoing(true)
            .addAction(0, "إلغاء", cancelIntent)
        if (indeterminate || progress == null) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, progress.toInt().coerceIn(0, 100), false)
        }
        return builder.build()
    }

    private fun notifyDone(title: String, audioOnly: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(
            NOTIF_DONE_ID,
            baseNotification(if (audioOnly) "الصوت جاهز" else "الفيديو جاهز", title).setAutoCancel(true).build()
        )
    }

    private fun startForegroundWith(notif: Notification) {
        ensureChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun finishService() {
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "videodownloader:download"
            ).apply { acquire(20 * 60 * 1000L) }
        } catch (e: Exception) {
            // الخدمة الأمامية تكفي غالبا، لكن غياب WakeLock قد يوقف التحميل
            DiagnosticLog.add("تعذّر أخذ WakeLock أثناء التحميل: ${e.message}")
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {
            DiagnosticLog.addOnce(
                "wakelock-release",
                "تعذّر تحرير WakeLock: ${e.message}"
            )
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.brahim.videodownloader.START"
        const val ACTION_CANCEL = "com.brahim.videodownloader.CANCEL"
        const val EXTRA_URL = "url"
        const val EXTRA_AUDIO_ONLY = "audioOnly"
        const val EXTRA_QUALITY = "quality"
        const val EXTRA_NO_WATERMARK = "noWatermark"
        private const val PROCESS_ID = "download"
        private const val CHANNEL_ID = "download"
        private const val NOTIF_ID = 1001
        private const val NOTIF_DONE_ID = 1002

        fun start(context: Context, url: String, audioOnly: Boolean, quality: Int, noWatermark: Boolean = true) {
            val intent = Intent(context, ExtractService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_AUDIO_ONLY, audioOnly)
                .putExtra(EXTRA_QUALITY, quality)
                .putExtra(EXTRA_NO_WATERMARK, noWatermark)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            context.startService(
                Intent(context, ExtractService::class.java).setAction(ACTION_CANCEL)
            )
        }
    }
}
