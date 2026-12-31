package com.brahim.videodownloader

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow

/** رابط وصل عبر مشاركة من تطبيق آخر. */
object SharedUrl {
    val url = MutableStateFlow<String?>(null)
}

/** رابط مدعوم وُجد في الحافظة عند فتح التطبيق. */
object ClipboardHint {
    val url = MutableStateFlow<String?>(null)
}

class MainActivity : ComponentActivity() {

    private var clipboardChecked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        AdsManager.init(this)
        Engine.warmUp(this, lifecycleScope)
        setContent {
            VideoTheme {
                AppScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // كشف رابط مدعوم في الحافظة عند فتح التطبيق (مرة واحدة لكل تشغيل)
        if (!clipboardChecked) {
            clipboardChecked = true
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(this)?.toString()
                val found = extractUrlFromText(text)
                if (found != null && isSupportedUrl(found)) {
                    ClipboardHint.url.value = found
                }
            } catch (e: Exception) {
                // الحافظة اختيارية، وفحصها مرة واحدة لكل تشغيل
                DiagnosticLog.add("تعذّر فحص الحافظة عن رابط مدعوم: ${e.message}")
            }
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
            val found = extractUrlFromText(shared)
            if (found != null) SharedUrl.url.value = found
        }
    }
}
