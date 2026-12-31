package com.brahim.videodownloader

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/**
 * معرّفات الإعلانات في مكان واحد.
 *
 * هذي معرّفات AdMob الحقيقية تاع براهيم (حساب brahim.zemih.1998@gmail.com،
 * تطبيق «محمّل الفيديو»). التبديل يكون هنا وفي AndroidManifest.xml
 * ‏(APPLICATION_ID) برك.
 * حالة التطبيق في AdMob «يتطلب مراجعة» وملف الدفع ما كملش،
 * فالإعلانات الحقيقية ممكن ما تظهرش حتى يكمل ملف الدفع وتتم المراجعة.
 */
object AdsConfig {
    const val APP_ID = "ca-app-pub-6633122020547193~1842660004"
    const val BANNER_UNIT_ID = "ca-app-pub-6633122020547193/4762880548"
    const val INTERSTITIAL_UNIT_ID = "ca-app-pub-6633122020547193/8024924975"
    const val REWARDED_UNIT_ID = "ca-app-pub-6633122020547193/9552172796"

    /** سقف تكرار الإعلان الكامل بعد النجاح: مرة كل 3 دقائق كحد أقصى. */
    const val INTERSTITIAL_MIN_INTERVAL_MS = 3 * 60 * 1000L
}

/**
 * إدارة الإعلانات:
 * - مكافأة Rewarded قبل التحميل النظيف بلا علامة المنصة.
 * - إعلان كامل Interstitial بعد نجاح التحميل، بسقف تكرار.
 * - بانر صغير في الأسفل.
 * حتى فشل إعلان ما يطيّحش التحميل، وكل فشل يتسجل مرة وحدة.
 */
object AdsManager {
    private var interstitial: InterstitialAd? = null
    private var interstitialLoading = false
    private var lastInterstitialAtMs = 0L
    private var lastInterstitialForResult: String? = null

    private var rewarded: RewardedAd? = null
    private var rewardedLoading = false
    private var rewardedWaiters = mutableListOf<(Boolean) -> Unit>()

    fun init(context: Context) {
        try {
            MobileAds.initialize(context) { }
        } catch (e: Exception) {
            DiagnosticLog.addOnce("ads-init", "تعذّرت تهيئة إعلانات AdMob: ${e.message}")
        }
        preloadInterstitial(context)
        preloadRewarded(context)
    }

    // ---------- إعلان المكافأة: بوابة التحميل النظيف ----------

    fun isRewardedReady(): Boolean = rewarded != null
    fun isRewardedLoading(): Boolean = rewardedLoading

    /** يحضّر إعلان مكافأة، وينادي onReady(true) كي يجهز ولا false كي يفشل. */
    fun preloadRewarded(context: Context, onReady: ((Boolean) -> Unit)? = null) {
        if (rewarded != null) {
            onReady?.invoke(true)
            return
        }
        if (onReady != null) rewardedWaiters.add(onReady)
        if (rewardedLoading) return
        rewardedLoading = true
        try {
            RewardedAd.load(
                context.applicationContext,
                AdsConfig.REWARDED_UNIT_ID,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedLoading = false
                        rewarded = ad
                        notifyRewardedWaiters(true)
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        rewardedLoading = false
                        rewarded = null
                        DiagnosticLog.addOnce(
                            "ads-rewarded-load-${error.code}",
                            "تعذّر تحميل إعلان المكافأة (${error.code}): ${error.message}"
                        )
                        notifyRewardedWaiters(false)
                    }
                }
            )
        } catch (e: Exception) {
            rewardedLoading = false
            DiagnosticLog.addOnce("ads-rewarded-load-ex", "تعذّر طلب إعلان المكافأة: ${e.message}")
            notifyRewardedWaiters(false)
        }
    }

    private fun notifyRewardedWaiters(ready: Boolean) {
        val waiters = rewardedWaiters
        rewardedWaiters = mutableListOf()
        waiters.forEach { it(ready) }
    }

    /** يلغي انتظار إعلان المكافأة بلا ما يوقف التحضير في الخلفية. */
    fun cancelRewardedWait() {
        rewardedWaiters = mutableListOf()
    }

    /**
     * يعرض إعلان المكافأة الجاهز.
     * onRewardEarned كي يكمل المستخدم ويأخذ المكافأة،
     * onClosedEarly كي يسكّر قبل النهاية، onFailed كي ما يقدرش يتعرض.
     */
    fun showRewarded(
        activity: Activity,
        onRewardEarned: () -> Unit,
        onClosedEarly: () -> Unit,
        onFailed: () -> Unit
    ) {
        val ad = rewarded
        if (ad == null) {
            preloadRewarded(activity)
            onFailed()
            return
        }
        rewarded = null
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadRewarded(activity)
                if (earned) onRewardEarned() else onClosedEarly()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                DiagnosticLog.addOnce(
                    "ads-rewarded-show-${error.code}",
                    "تعذّر عرض إعلان المكافأة (${error.code}): ${error.message}"
                )
                preloadRewarded(activity)
                onFailed()
            }
        }
        try {
            ad.show(activity) { earned = true }
        } catch (e: Exception) {
            DiagnosticLog.addOnce("ads-rewarded-show-ex", "تعذّر عرض إعلان المكافأة: ${e.message}")
            preloadRewarded(activity)
            onFailed()
        }
    }

    // ---------- الإعلان الكامل بعد نجاح التحميل ----------

    fun preloadInterstitial(context: Context) {
        if (interstitial != null || interstitialLoading) return
        interstitialLoading = true
        try {
            InterstitialAd.load(
                context.applicationContext,
                AdsConfig.INTERSTITIAL_UNIT_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialLoading = false
                        interstitial = ad
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitialLoading = false
                        interstitial = null
                        DiagnosticLog.addOnce(
                            "ads-interstitial-load-${error.code}",
                            "تعذّر تحميل الإعلان الكامل (${error.code}): ${error.message}"
                        )
                    }
                }
            )
        } catch (e: Exception) {
            interstitialLoading = false
            DiagnosticLog.addOnce("ads-interstitial-load-ex", "تعذّر طلب الإعلان الكامل: ${e.message}")
        }
    }

    /**
     * يعرض الإعلان الكامل بعد نجاح تحميل، مرة لكل نتيجة
     * وبسقف مرة كل 3 دقائق. إذا ما كانش جاهز ما يحبسش النتيجة.
     */
    fun maybeShowInterstitial(activity: Activity, resultKey: String) {
        if (resultKey == lastInterstitialForResult) return
        val now = System.currentTimeMillis()
        if (now - lastInterstitialAtMs < AdsConfig.INTERSTITIAL_MIN_INTERVAL_MS) return
        val ad = interstitial
        if (ad == null) {
            preloadInterstitial(activity)
            return
        }
        interstitial = null
        lastInterstitialAtMs = now
        lastInterstitialForResult = resultKey
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadInterstitial(activity)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                DiagnosticLog.addOnce(
                    "ads-interstitial-show-${error.code}",
                    "تعذّر عرض الإعلان الكامل (${error.code}): ${error.message}"
                )
                preloadInterstitial(activity)
            }
        }
        try {
            ad.show(activity)
        } catch (e: Exception) {
            DiagnosticLog.addOnce("ads-interstitial-show-ex", "تعذّر عرض الإعلان الكامل: ${e.message}")
            preloadInterstitial(activity)
        }
    }
}

/** بانر صغير أسفل الشاشة، خارج منطقة التمرير حتى ما يزاحمش المحتوى. */
@Composable
fun BannerAd() {
    val context = LocalContext.current
    val adView = remember {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = AdsConfig.BANNER_UNIT_ID
            adListener = object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    DiagnosticLog.addOnce(
                        "ads-banner-load-${error.code}",
                        "تعذّر تحميل إعلان البانر (${error.code}): ${error.message}"
                    )
                }
            }
        }
    }
    DisposableEffect(adView) {
        try {
            adView.loadAd(AdRequest.Builder().build())
        } catch (e: Exception) {
            DiagnosticLog.addOnce("ads-banner-load-ex", "تعذّر طلب إعلان البانر: ${e.message}")
        }
        onDispose { adView.destroy() }
    }
    AndroidView(
        factory = { adView },
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentWidth(Alignment.CenterHorizontally)
    )
}
