package com.brahim.videodownloader

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

/*
 * هوية «بثّ»: أسود دافئ مائل للأخضر، ليموني إشارة واحد،
 * ثقوب شريط فيلم كموتيف، عنوان عربي كبير، صفوف كثيفة للتاريخ.
 * انضباط Astryx في Compose: توكنز ثابتة، لون تمييز واحد،
 * حركة لها غرض، وبلا تدرجات ولا زجاج ولا emoji.
 */
object Palette {
    val Bg = Color(0xFF0C0E0A)
    val Surface = Color(0xFF151812)
    val Surface2 = Color(0xFF1C2018)
    val Line = Color(0xFF2C3226)
    val Ink = Color(0xFFF4F2E7)
    val Muted = Color(0xFFB4B8A6)
    val Accent = Color(0xFFD9F24F)
    val AccentInk = Color(0xFF161A08)
    val Danger = Color(0xFFFF8A70)
    val Off = Color(0xFF3A4032)
}

@Composable
fun VideoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            onPrimary = Palette.AccentInk,
            background = Palette.Bg,
            onBackground = Palette.Ink,
            surface = Palette.Surface,
            onSurface = Palette.Ink,
            error = Palette.Danger
        ),
        content = content
    )
}

/** هل فعّل المستخدم تقليل الحركة في النظام؟ */
private fun reducedMotion(context: Context): Boolean = try {
    Settings.Global.getFloat(
        context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
    ) == 0f
} catch (e: Exception) {
    DiagnosticLog.addOnce("reduced-motion", "تعذّر قراءة إعداد تقليل الحركة: ${e.message}")
    false
}

@Composable
fun AppScreen() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val clipboard = LocalClipboardManager.current
        val calm = remember { reducedMotion(context) }

        var urlField by remember { mutableStateOf("") }
        var quality by remember { mutableStateOf(720) }
        var audioOnly by remember { mutableStateOf(false) }
        var noWatermark by remember { mutableStateOf(true) }
        var localError by remember { mutableStateOf<String?>(null) }
        var infoMessage by remember { mutableStateOf<String?>(null) }
        var updating by remember { mutableStateOf(false) }
        var menuOpen by remember { mutableStateOf(false) }
        var clipboardDismissed by remember { mutableStateOf(false) }
        // بوابة إعلان المكافأة قبل التحميل النظيف
        var adGate by remember { mutableStateOf<String?>(null) }
        var pendingUrl by remember { mutableStateOf<String?>(null) }
        var appeared by remember { mutableStateOf(calm) }
        LaunchedEffect(Unit) { appeared = true }

        val state by ExtractionState.state.collectAsState()
        val engineReady by ExtractionState.engineReady.collectAsState()
        val engineMessage by ExtractionState.engineMessage.collectAsState()
        val sharedUrl by SharedUrl.url.collectAsState()
        val clipboardUrl by ClipboardHint.url.collectAsState()
        val history by remember {
            AppDatabase.get(context).historyDao().observeAll()
        }.collectAsState(initial = emptyList())

        val notifPermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { /* الإشعار مساعد، التحميل يخدم بلا بيه */ }

        LaunchedEffect(sharedUrl) {
            sharedUrl?.let {
                urlField = it
                localError = null
                infoMessage = "وصل الرابط من المشاركة. اختر الجودة واضغط حمّل."
                SharedUrl.url.value = null
            }
        }

        val working = state is ExtractState.Working || state is ExtractState.Preparing

        // إعلان كامل بعد نجاح التحميل، بسقف مرة كل 3 دقائق، بلا ما يحبس النتيجة
        LaunchedEffect(state) {
            val done = state as? ExtractState.Done ?: return@LaunchedEffect
            (context as? Activity)?.let {
                AdsManager.maybeShowInterstitial(it, done.result.uri)
            }
        }
        val detectedPlatform = remember(urlField) {
            val u = extractUrlFromText(urlField) ?: urlField.trim()
            if (u.isNotBlank() && isSupportedUrl(u)) platformName(u) else null
        }

        fun beginDownload(url: String, clean: Boolean) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            ExtractService.start(context, url, audioOnly, quality, clean)
        }

        fun showRewardedThenDownload(url: String) {
            val activity = context as? Activity
            if (activity == null) {
                adGate = "notready"
                return
            }
            adGate = null
            AdsManager.showRewarded(
                activity,
                onRewardEarned = {
                    infoMessage = "كمل الإعلان، يبدأ التحميل النظيف."
                    beginDownload(url, clean = true)
                },
                onClosedEarly = { adGate = "closed" },
                onFailed = { adGate = "notready" }
            )
        }

        fun requestCleanDownload(url: String) {
            pendingUrl = url
            if (AdsManager.isRewardedReady()) {
                showRewardedThenDownload(url)
            } else {
                adGate = "preparing"
                AdsManager.preloadRewarded(context) { ready ->
                    if (adGate == "preparing" && pendingUrl == url) {
                        if (ready) showRewardedThenDownload(url)
                        else adGate = "notready"
                    }
                }
            }
        }

        fun startDownload() {
            val url = (extractUrlFromText(urlField) ?: urlField).trim()
            val error = validateUrl(url)
            if (error != null) {
                localError = error
                return
            }
            localError = null
            infoMessage = null
            // النظيف بلا علامة يمر بإعلان مكافأة؛ بعلامة والصوت MP3 بلا إعلان
            if (noWatermark && !audioOnly) requestCleanDownload(url)
            else beginDownload(url, clean = noWatermark)
        }

        // تجاوب كامل مع كثافة الشاشة: المحتوى محدود العرض في الوسط
        // على اللوحات والأفقي، والحشوة والخط يتكيفان مع العرض الضيق.
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Palette.Bg)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val screenWidth = maxWidth
            val compact = screenWidth < 360.dp
            val expanded = screenWidth >= 600.dp
            val sidePadding = when {
                compact -> 16.dp
                expanded -> 32.dp
                else -> 20.dp
            }
            val titleSize = when {
                compact -> 42.sp
                expanded -> 56.sp
                else -> 52.sp
            }
            val fontScale = LocalDensity.current.fontScale
        Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = sidePadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
          Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            Spacer(Modifier.height(18.dp))
            AnimatedVisibility(
                visible = appeared,
                enter = if (calm) fadeIn(tween(0)) else fadeIn(tween(350)) +
                    slideInVertically(tween(350)) { it / 3 }
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f)) { FilmStrip() }
                        Spacer(Modifier.width(12.dp))
                        Box {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, Palette.Line, CircleShape)
                                    .clickable { menuOpen = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(Modifier.size(20.dp)) {
                                    val r = size.minDimension * 0.11f
                                    listOf(0.22f, 0.5f, 0.78f).forEach { f ->
                                        drawCircle(
                                            Palette.Muted, r,
                                            Offset(size.width / 2f, size.height * f)
                                        )
                                    }
                                }
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                modifier = Modifier.background(Palette.Surface)
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (updating) "جارٍ التحديث…" else "حدّث yt-dlp",
                                            color = Palette.Ink
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        if (!updating) {
                                            updating = true
                                            scope.launch {
                                                infoMessage = Engine.updateNow(context)
                                                updating = false
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("شارك سجل التشخيص", color = Palette.Ink) },
                                    onClick = {
                                        menuOpen = false
                                        val log = DiagnosticLog.load(context)
                                        if (log.isBlank()) {
                                            infoMessage = "سجل التشخيص فارغ. جرّب تحميلاً أولاً."
                                        } else {
                                            shareText(context, "سجل تشخيص محمّل الفيديو", log)
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("انسخ السجل", color = Palette.Ink) },
                                    onClick = {
                                        menuOpen = false
                                        val log = DiagnosticLog.load(context)
                                        if (log.isBlank()) {
                                            infoMessage = "سجل التشخيص فارغ. جرّب تحميلاً أولاً."
                                        } else {
                                            clipboard.setText(AnnotatedString(log))
                                            infoMessage = "تنسخ سجل التشخيص."
                                        }
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "محمّل\nالفيديو",
                        color = Palette.Ink,
                        fontSize = titleSize,
                        lineHeight = titleSize * 1.12f,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "الصق رابطاً، اختر الجودة، وخليه عندك في المعرض.",
                        color = Palette.Muted,
                        fontSize = 16.sp,
                        lineHeight = 24.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("YouTube", "TikTok", "Instagram", "Facebook", "Bilibili")
                                .forEach { name ->
                                    PlatformChip(
                                        name,
                                        active = detectedPlatform == name,
                                        compact = compact || fontScale > 1.15f
                                    )
                                }
                        }
                        Spacer(Modifier.width(if (compact) 10.dp else 14.dp))
                        LogoMark(compact = compact)
                    }
                }
            }

            Spacer(Modifier.height(26.dp))

            // كشف الحافظة
            val hint = clipboardUrl
            if (hint != null && !clipboardDismissed && urlField.isBlank()) {
                NoticeBar(
                    text = "لقينا رابط ${platformName(hint)} في الحافظة.",
                    actionLabel = "استعملو",
                    onAction = {
                        urlField = hint
                        clipboardDismissed = true
                    },
                    onDismiss = { clipboardDismissed = true }
                )
                Spacer(Modifier.height(14.dp))
            }

            // الرابط
            SectionLabel("الرابط")
            OutlinedTextField(
                value = urlField,
                onValueChange = {
                    urlField = it
                    localError = null
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text("https://…", color = Palette.Muted, fontFamily = FontFamily.Monospace)
                },
                singleLine = false,
                minLines = 2,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                colors = fieldColors(),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(10.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SmallAction("الصق من الحافظة") {
                    val text = clipboard.getText()?.text
                    val found = extractUrlFromText(text)
                    if (found != null) {
                        urlField = found
                        localError = null
                    } else {
                        localError = "ما كاش رابط في الحافظة. انسخ رابط فيديو أولاً."
                    }
                }
                if (urlField.isNotBlank()) {
                    SmallAction("امسح") { urlField = "" }
                }
            }

            Spacer(Modifier.height(24.dp))

            // الجودة
            SectionLabel("الجودة")
            if (compact || fontScale > 1.15f) {
                // عرض ضيق أو خط مكبّر: صفان حتى لا ينكسر أي اسم
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(360, 720).forEach { q ->
                            QualityChip(
                                label = "${q}p",
                                selected = !audioOnly && quality == q,
                                modifier = Modifier.weight(1f)
                            ) {
                                quality = q
                                audioOnly = false
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QualityChip(
                            label = "1080p",
                            selected = !audioOnly && quality == 1080,
                            modifier = Modifier.weight(1f)
                        ) {
                            quality = 1080
                            audioOnly = false
                        }
                        QualityChip(
                            label = "صوت MP3",
                            selected = audioOnly,
                            modifier = Modifier.weight(1f)
                        ) { audioOnly = true }
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(360, 720, 1080).forEach { q ->
                        QualityChip(
                            label = "${q}p",
                            selected = !audioOnly && quality == q,
                            modifier = Modifier.weight(1f)
                        ) {
                            quality = q
                            audioOnly = false
                        }
                    }
                    QualityChip(
                        label = "صوت MP3",
                        selected = audioOnly,
                        modifier = Modifier.weight(1.2f)
                    ) { audioOnly = true }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (audioOnly) "الصوت برك، MP3 بجودة 192k، يتحفظ في الموسيقى."
                else "أفضل نسخة حتى ${quality}p، تتحفظ في الأفلام/محمّل الفيديو.",
                color = Palette.Muted,
                fontSize = 13.sp
            )

            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Surface)
                    .border(1.dp, Palette.Line, RoundedCornerShape(14.dp))
                    .clickable { noWatermark = !noWatermark }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "بلا علامة المنصة",
                        color = Palette.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (noWatermark) "مفعّل: نسخة نظيفة بعد إعلان قصير."
                        else "مغلق: نسخة بعلامة المنصة إن توفرت، مثلا TikTok.",
                        color = Palette.Muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = noWatermark,
                    onCheckedChange = { noWatermark = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Palette.AccentInk,
                        checkedTrackColor = Palette.Accent,
                        uncheckedThumbColor = Palette.Muted,
                        uncheckedTrackColor = Palette.Surface2,
                        uncheckedBorderColor = Palette.Line
                    )
                )
            }

            Spacer(Modifier.height(22.dp))

            // زر التحميل / الإلغاء
            if (working) {
                OutlinedButton(
                    onClick = { ExtractService.cancel(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 58.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("إلغاء التحميل", color = Palette.Danger, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = { startDownload() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 58.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.Accent,
                        contentColor = Palette.AccentInk
                    )
                ) {
                    Text(
                        if (audioOnly) "حمّل الصوت" else "حمّل الفيديو",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // الحالة
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                when (val s = state) {
                    is ExtractState.Preparing -> WorkingCard(s.message, null, null, calm)
                    is ExtractState.Working -> WorkingCard(s.stage, s.progress, s.title, calm)
                    is ExtractState.Done -> ResultCard(
                        s.result,
                        onPlay = { playFile(context, s.result.uri, s.result.format) },
                        onShare = { shareFile(context, s.result.uri, s.result.title, s.result.format) }
                    )
                    is ExtractState.Failed -> ErrorBox(s.message)
                    is ExtractState.Cancelled -> NoticeBar(
                        text = "توقف التحميل. تقدر تعاود وقت ما حبيت.",
                        actionLabel = null, onAction = {}, onDismiss = null
                    )
                    is ExtractState.Idle -> {
                        if (!engineReady) {
                            WorkingCard(engineMessage, null, null, calm)
                        }
                    }
                }
            }
            localError?.let {
                Spacer(Modifier.height(12.dp))
                ErrorBox(it)
            }
            infoMessage?.let {
                Spacer(Modifier.height(12.dp))
                NoticeBar(it, null, {}, null)
            }

            Spacer(Modifier.height(30.dp))
            FilmStrip()
            Spacer(Modifier.height(18.dp))

            // التاريخ
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "تحميلاتك",
                    color = Palette.Ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.weight(1f)
                )
                if (history.isNotEmpty()) {
                    Text(
                        "${history.size}",
                        color = Palette.AccentInk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Palette.Accent, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            if (history.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, Palette.Line, RoundedCornerShape(16.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("ما حمّلت والو بعد", color = Palette.Ink, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "أول فيديو تحمّلو يظهر هنا، تقدر تشغّلو وتشاركو من نفس المكان.",
                        color = Palette.Muted, fontSize = 14.sp, lineHeight = 21.sp
                    )
                }
            } else {
                history.forEach { item ->
                    HistoryRow(
                        item = item,
                        onPlay = { playFile(context, item.uri, item.format) },
                        onShare = { shareFile(context, item.uri, item.title, item.format) },
                        onDelete = {
                            scope.launch(Dispatchers.IO) {
                                deleteHistoryFile(context, item)
                                AppDatabase.get(context).historyDao().delete(item)
                            }
                        }
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }

            Spacer(Modifier.height(10.dp))
            Spacer(Modifier.height(28.dp))
          }
        }
            BannerAd()
        }

            // حوار بوابة إعلان المكافأة
            when (adGate) {
                "preparing" -> AlertDialog(
                    onDismissRequest = {
                        AdsManager.cancelRewardedWait()
                        adGate = null
                    },
                    containerColor = Palette.Surface,
                    title = { Text("الإعلان يتحضّر", color = Palette.Ink) },
                    text = {
                        Text(
                            "استنى شوية، إعلان التحميل النظيف يتحضّر.",
                            color = Palette.Muted
                        )
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = {
                            AdsManager.cancelRewardedWait()
                            adGate = null
                        }) { Text("إلغاء", color = Palette.Muted) }
                    }
                )
                "notready", "closed" -> AlertDialog(
                    onDismissRequest = { adGate = null },
                    containerColor = Palette.Surface,
                    title = {
                        Text(
                            if (adGate == "closed") "سكّرت الإعلان قبل ما يكمل"
                            else "ما كانش إعلان جاهز",
                            color = Palette.Ink
                        )
                    },
                    text = {
                        Text(
                            if (adGate == "closed")
                                "التحميل النظيف يبدأ غير كي يكمل الإعلان. عاود المحاولة ولا حمّل بعلامة المنصة بلا إعلان."
                            else
                                "ما قدرناش نجيبو إعلان ضك. عاود المحاولة ولا حمّل بعلامة المنصة بلا إعلان.",
                            color = Palette.Muted
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingUrl?.let { requestCleanDownload(it) }
                        }) { Text("عاود المحاولة", color = Palette.Accent) }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = {
                                adGate = null
                                pendingUrl?.let { beginDownload(it, clean = false) }
                            }) { Text("حمّل بعلامة", color = Palette.Ink) }
                            TextButton(onClick = { adGate = null }) {
                                Text("إلغاء", color = Palette.Muted)
                            }
                        }
                    }
                )
            }
        }
    }
}

// ---------- عناصر الهوية ----------


/** علامة التطبيق: كبسولة شريط فيلم ومثلث تشغيل ليموني، نفس أيقونة التطبيق. */
@Composable
private fun LogoMark(compact: Boolean = false) {
    Canvas(
        Modifier.size(
            width = if (compact) 44.dp else 54.dp,
            height = if (compact) 68.dp else 84.dp
        )
    ) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Palette.Surface,
            cornerRadius = CornerRadius(w / 2f, w / 2f),
            size = size
        )
        drawRoundRect(
            color = Palette.Line,
            cornerRadius = CornerRadius(w / 2f, w / 2f),
            size = size,
            style = Stroke(width = 2f)
        )
        // ثقوب الفيلم على الجانبين
        val holeW = w * 0.11f
        val holeH = h * 0.075f
        listOf(0.16f, 0.38f, 0.60f, 0.82f).forEach { f ->
            drawRoundRect(
                Palette.Off,
                topLeft = Offset(w * 0.10f, h * f - holeH / 2f),
                size = Size(holeW, holeH),
                cornerRadius = CornerRadius(3f, 3f)
            )
            drawRoundRect(
                Palette.Off,
                topLeft = Offset(w * 0.79f, h * f - holeH / 2f),
                size = Size(holeW, holeH),
                cornerRadius = CornerRadius(3f, 3f)
            )
        }
        // مثلث التشغيل الليموني
        val tri = Path().apply {
            moveTo(w * 0.40f, h * 0.34f)
            lineTo(w * 0.68f, h * 0.50f)
            lineTo(w * 0.40f, h * 0.66f)
            close()
        }
        drawPath(tri, Palette.Accent)
    }
}

/** ثقوب شريط فيلم: الموتيف الوحيد، يتكرر كفاصل. */
@Composable
private fun FilmStrip() {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val count = (maxWidth.value / 30f).toInt().coerceIn(8, 20)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        repeat(count) {
            Box(
                Modifier
                    .size(width = 10.dp, height = 14.dp)
                    .background(Palette.Off, RoundedCornerShape(3.dp))
            )
        }
    }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = Palette.Ink,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
private fun PlatformChip(name: String, active: Boolean, compact: Boolean = false) {
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .border(
                1.dp,
                if (active) Palette.Accent else Palette.Line,
                CircleShape
            )
            .background(if (active) Palette.Surface2 else Palette.Bg, CircleShape)
            .padding(
                horizontal = if (compact) 9.dp else 12.dp,
                vertical = if (compact) 6.dp else 7.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(7.dp)
                .background(if (active) Palette.Accent else Palette.Off, CircleShape)
        )
        Spacer(Modifier.width(if (compact) 5.dp else 7.dp))
        Text(
            name,
            color = if (active) Palette.Ink else Palette.Muted,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun QualityChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Palette.Accent else Palette.Surface)
            .border(
                1.dp,
                if (selected) Palette.Accent else Palette.Line,
                RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) Palette.AccentInk else Palette.Ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SmallAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, if (danger) Palette.Danger else Palette.Line, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (danger) Palette.Danger else Palette.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun NoticeBar(
    text: String,
    actionLabel: String?,
    onAction: () -> Unit,
    onDismiss: (() -> Unit)?
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.Surface, RoundedCornerShape(14.dp))
            .border(1.dp, Palette.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text, color = Palette.Ink, fontSize = 14.sp, lineHeight = 20.sp,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                actionLabel, color = Palette.Accent, fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onAction() }
                    .padding(horizontal = 10.dp, vertical = 12.dp)
            )
        }
        if (onDismiss != null) {
            Text(
                "تجاهل", color = Palette.Muted, fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onDismiss() }
                    .padding(horizontal = 10.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun ErrorBox(message: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(Palette.Surface, RoundedCornerShape(14.dp))
            .border(1.dp, Palette.Danger, RoundedCornerShape(14.dp))
            .padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive }
    ) {
        Text(message, color = Palette.Danger, fontSize = 15.sp, lineHeight = 22.sp)
    }
}

/** تقدم حي: أعمدة تنبض مع النسبة، بلا دوران بلا معنى. */
@Composable
private fun WorkingCard(stage: String, progress: Float?, title: String?, calm: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, Palette.Line, RoundedCornerShape(16.dp))
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulseBars(active = !calm)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stage, color = Palette.Ink, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                title?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it, color = Palette.Muted, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            progress?.let {
                Text(
                    "${it.toInt()}%",
                    color = Palette.Accent,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        // شريط تقدم مقسم كإطارات فيلم
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val filled = ((progress ?: 0f) / 100f * 24).toInt()
            repeat(24) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .background(
                            if (progress != null && i < filled) Palette.Accent else Palette.Off,
                            RoundedCornerShape(2.dp)
                        )
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "يقدر يكمل في الخلفية، الإشعار يبقى معاك.",
            color = Palette.Muted, fontSize = 12.sp
        )
    }
}

@Composable
private fun PulseBars(active: Boolean) {
    val heights = listOf(14, 26, 18, 30, 12)
    if (!active) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            heights.forEach { h ->
                Box(
                    Modifier
                        .size(width = 5.dp, height = h.dp)
                        .background(Palette.Accent, RoundedCornerShape(3.dp))
                )
            }
        }
        return
    }
    val transition = rememberInfiniteTransition(label = "pulse")
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        heights.forEachIndexed { i, h ->
            val scale by transition.animateFloat(
                initialValue = 0.45f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(520, delayMillis = i * 110, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "bar$i"
            )
            Box(
                Modifier
                    .size(width = 5.dp, height = (h * scale).dp)
                    .background(Palette.Accent, RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun ResultCard(result: ExtractResult, onPlay: () -> Unit, onShare: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, Palette.Accent, RoundedCornerShape(16.dp))
            .padding(18.dp)
    ) {
        Text(
            if (result.format == "mp3") "الصوت عندك" else "الفيديو عندك",
            color = Palette.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbnailImage(result.thumbnailUrl, 80)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    result.title, color = Palette.Ink, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 22.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        append(result.platform)
                        result.uploader?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                    },
                    color = Palette.Muted, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${qualityLabel(result.format, result.quality)} · " +
                        "${formatDuration(result.durationSec)} · ${formatSize(result.sizeBytes)}",
                    color = Palette.Muted, fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    "تحفظ في ${result.savedWhere}",
                    color = Palette.Muted, fontSize = 12.sp
                )
                result.note?.let {
                    Text(it, color = Palette.Muted, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPlay,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Accent,
                    contentColor = Palette.AccentInk
                )
            ) {
                Text("شغّل", fontSize = 16.sp, fontWeight = FontWeight.Black)
            }
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("شارك", color = Palette.Ink, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HistoryRow(
    item: HistoryItem,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.Surface, RoundedCornerShape(14.dp))
            .border(1.dp, Palette.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbnailImage(item.thumbnailUrl, 52)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title, color = Palette.Ink, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 20.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${item.platform} · ${qualityLabel(item.format, item.quality)} · " +
                        "${formatDuration(item.durationSec)} · ${formatSize(item.sizeBytes)}",
                    color = Palette.Muted, fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    formatDate(item.createdAt),
                    color = Palette.Muted, fontSize = 12.sp
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (confirmDelete) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "نحذف الملف والسجل؟", color = Palette.Danger, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                SmallAction("إيه، احذف", danger = true) {
                    confirmDelete = false
                    onDelete()
                }
                SmallAction("لا") { confirmDelete = false }
            }
        } else {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SmallAction("شغّل") { onPlay() }
                SmallAction("شارك") { onShare() }
                SmallAction("احذف", danger = true) { confirmDelete = true }
            }
        }
    }
}

private fun qualityLabel(format: String, quality: Int): String =
    if (format == "mp3") "MP3 ${quality}k" else "${quality}p ${format.uppercase()}"

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Palette.Ink,
    unfocusedTextColor = Palette.Ink,
    focusedBorderColor = Palette.Accent,
    unfocusedBorderColor = Palette.Line,
    focusedContainerColor = Palette.Surface,
    unfocusedContainerColor = Palette.Surface,
    cursorColor = Palette.Accent
)

@Composable
private fun ThumbnailImage(url: String?, sizeDp: Int) {
    var bitmap by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            try {
                URL(url).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (e: Exception) {
                DiagnosticLog.addOnce("thumbnail", "تعذّر تحميل الصورة المصغرة: ${e.message}")
                null
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        // بديل مصمم: إطار فيلم فارغ بدل فراغ
        Box(
            Modifier
                .size(sizeDp.dp)
                .background(Palette.Surface2, RoundedCornerShape(10.dp))
                .border(1.dp, Palette.Line, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(width = 14.dp, height = 18.dp)
                    .background(Palette.Off, RoundedCornerShape(3.dp))
            )
        }
    }
}

// ---------- أفعال الملفات ----------

private fun uriFor(context: Context, uriString: String): Uri =
    if (uriString.startsWith("content://")) Uri.parse(uriString)
    else FileProvider.getUriForFile(
        context, "${context.packageName}.files", File(uriString)
    )

private fun mimeFor(format: String): String = when (format) {
    "mp3" -> "audio/mpeg"
    "webm" -> "video/webm"
    "mkv" -> "video/x-matroska"
    else -> "video/mp4"
}

private fun playFile(context: Context, uriString: String, format: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriFor(context, uriString), mimeFor(format))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "شغّل بـ"))
    } catch (e: Exception) {
        DiagnosticLog.add("تعذّر تشغيل الملف: ${e.message}")
    }
}

private fun shareFile(context: Context, uriString: String, title: String, format: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeFor(format)
            putExtra(Intent.EXTRA_STREAM, uriFor(context, uriString))
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "شارك الملف"))
    } catch (e: Exception) {
        DiagnosticLog.add("تعذّرت مشاركة الملف: ${e.message}")
    }
}

private fun shareText(context: Context, subject: String, text: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, subject))
    } catch (e: Exception) {
        DiagnosticLog.add("تعذّرت مشاركة النص: ${e.message}")
    }
}

private fun deleteHistoryFile(context: Context, item: HistoryItem) {
    try {
        if (item.uri.startsWith("content://")) {
            context.contentResolver.delete(Uri.parse(item.uri), null, null)
        } else {
            File(item.uri).delete()
        }
    } catch (e: Exception) {
        DiagnosticLog.add("تعذّر حذف ملف من التاريخ: ${e.message}")
    }
}
