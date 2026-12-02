package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.Slate200
import com.example.ui.theme.Slate400
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class QueueAdManager {
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    @Volatile
    private var initializationStarted = false

    @Volatile
    private var isLoadingInterstitial = false

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var interstitialAdUnitId: String = ""

    fun initialize(context: Context) {
        if (initializationStarted) return
        val appContext = context.applicationContext
        val appId = appContext.getString(R.string.admob_app_id).trim()
        interstitialAdUnitId = resolveInterstitialAdUnitId(appContext)
        if (appId.isBlank()) {
            Log.w(TAG, "admob_app_id is empty; skipping MobileAds initialization.")
            return
        }
        initializationStarted = true
        initScope.launch {
            runCatching {
                MobileAds.initialize(
                    appContext,
                    InitializationConfig.Builder(appId).build()
                ) {
                    _isSdkInitialized.value = true
                }
            }.onFailure { err ->
                initializationStarted = false
                Log.w(TAG, "MobileAds.initialize failed: ${err.localizedMessage}")
            }
        }
    }

    fun preloadInterstitial() {
        val unitId = interstitialAdUnitId
        if (unitId.isBlank() || !_isSdkInitialized.value || isLoadingInterstitial || interstitialAd != null) {
            return
        }
        isLoadingInterstitial = true
        mainHandler.post {
            runCatching {
                InterstitialAd.load(
                    AdRequest.Builder(unitId).build(),
                    object : AdLoadCallback<InterstitialAd> {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            isLoadingInterstitial = false
                            interstitialAd = ad
                        }

                        override fun onAdFailedToLoad(adError: LoadAdError) {
                            isLoadingInterstitial = false
                            interstitialAd = null
                            Log.w(TAG, "Interstitial ad failed to load: ${adError.message}")
                        }
                    }
                )
            }.onFailure { err ->
                isLoadingInterstitial = false
                Log.w(TAG, "InterstitialAd.load threw: ${err.localizedMessage}")
            }
        }
    }

    fun showInterstitialIfReady(
        activity: Activity?,
        onFinished: () -> Unit = {}
    ) {
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onFinished()
            return
        }
        if (interstitialAdUnitId.isBlank()) {
            interstitialAdUnitId = resolveInterstitialAdUnitId(activity.applicationContext)
        }
        val readyAd = interstitialAd
        if (readyAd == null) {
            preloadInterstitial()
            onFinished()
            return
        }

        interstitialAd = null
        readyAd.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdDismissedFullScreenContent() {
                preloadInterstitial()
                onFinished()
            }

            override fun onAdFailedToShowFullScreenContent(
                fullScreenContentError: FullScreenContentError
            ) {
                Log.w(TAG, "Interstitial failed to show: ${fullScreenContentError.message}")
                preloadInterstitial()
                onFinished()
            }
        }
        runCatching {
            readyAd.show(activity)
        }.onFailure { err ->
            Log.w(TAG, "InterstitialAd.show threw: ${err.localizedMessage}")
            preloadInterstitial()
            onFinished()
        }
    }

    companion object {
        private const val TAG = "QueueAdManager"
        const val TEST_BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
        const val TEST_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"

        fun resolveBannerAdUnitId(context: Context, isDebug: Boolean = BuildConfig.DEBUG): String {
            return if (isDebug) {
                TEST_BANNER_AD_UNIT_ID
            } else {
                context.getString(R.string.admob_banner_ad_unit_id).trim()
            }
        }

        fun resolveInterstitialAdUnitId(context: Context, isDebug: Boolean = BuildConfig.DEBUG): String {
            return if (isDebug) {
                TEST_INTERSTITIAL_AD_UNIT_ID
            } else {
                context.getString(R.string.admob_interstitial_ad_unit_id).trim()
            }
        }
    }
}

@Composable
fun AdMobBannerSlot(
    adManager: QueueAdManager,
    modifier: Modifier = Modifier
) {
    if (LocalInspectionMode.current) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "Ad Banner Preview",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate400
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val bannerUnitId = remember(context) {
        QueueAdManager.resolveBannerAdUnitId(context)
    }
    val isSdkInitialized by adManager.isSdkInitialized.collectAsStateWithLifecycle()
    if (bannerUnitId.isBlank() || !isSdkInitialized) {
        return
    }

    var isAdLoaded by remember(bannerUnitId) { mutableStateOf(false) }
    var hasLoadFailed by remember(bannerUnitId) { mutableStateOf(false) }
    val adView = remember(context, bannerUnitId) { AdView(context) }

    DisposableEffect(adView) {
        onDispose {
            runCatching { adView.destroy() }
        }
    }

    if (hasLoadFailed) {
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .testTag("admob_banner_slot")
    ) {
        val widthDp = maxWidth.value.toInt().coerceAtLeast(320)

        LaunchedEffect(adView, isSdkInitialized, bannerUnitId, widthDp) {
            runCatching {
                val adSize = AdSize.getLargeAnchoredAdaptiveBannerAdSize(context, widthDp)
                val adRequest = BannerAdRequest.Builder(bannerUnitId, adSize).build()
                adView.loadAd(
                    adRequest,
                    object : AdLoadCallback<BannerAd> {
                        override fun onAdLoaded(ad: BannerAd) {
                            hasLoadFailed = false
                            isAdLoaded = true
                        }

                        override fun onAdFailedToLoad(adError: LoadAdError) {
                            hasLoadFailed = true
                            isAdLoaded = false
                            Log.w("AdMobBannerSlot", "Banner failed to load: ${adError.message}")
                        }
                    }
                )
            }.onFailure {
                hasLoadFailed = true
                isAdLoaded = false
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            if (isAdLoaded) {
                HorizontalDivider(color = Slate200, thickness = 1.dp)
                Text(
                    text = "Sponsored",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = Slate400,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 2.dp)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isAdLoaded) {
                            Modifier.wrapContentHeight()
                        } else {
                            Modifier.height(1.dp).alpha(0f)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { adView },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
