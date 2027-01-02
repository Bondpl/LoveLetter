package com.bond.loveletter.monetization

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.bond.loveletter.BuildConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.gms.ads.rewarded.ServerSideVerificationOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

class RewardedAdManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sdkInitialized = AtomicBoolean(false)

    private var rewardedAd: RewardedAd? = null

    private val _isAdReady = MutableStateFlow(false)
    val isAdReady: StateFlow<Boolean> = _isAdReady.asStateFlow()

    private val _isLoadingAd = MutableStateFlow(false)
    val isLoadingAd: StateFlow<Boolean> = _isLoadingAd.asStateFlow()

    fun initialize() {
        if (!AdConsent.canRequestAds(appContext)) return
        if (sdkInitialized.compareAndSet(false, true)) {
            scope.launch {
                try {
                    // Our own phones always get test ads, even with the real ad unit
                    MobileAds.setRequestConfiguration(
                        RequestConfiguration.Builder()
                            .setTestDeviceIds(TEST_DEVICE_IDS)
                            .build()
                    )
                    MobileAds.initialize(appContext) {
                        mainHandler.post { loadAd() }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to initialize MobileAds", e)
                    sdkInitialized.set(false)
                }
            }
        } else {
            mainHandler.post { loadAd() }
        }
    }

    fun loadAd(onLoaded: (() -> Unit)? = null, onFailed: ((String) -> Unit)? = null) {
        mainHandler.post {
            if (!AdConsent.canRequestAds(appContext)) {
                onFailed?.invoke("Ad consent not gathered")
                return@post
            }
            if (rewardedAd != null) {
                _isAdReady.value = true
                onLoaded?.invoke()
                return@post
            }
            if (_isLoadingAd.value) {
                return@post
            }
            _isLoadingAd.value = true
            val adRequest = AdRequest.Builder().build()

            RewardedAd.load(
                appContext,
                BuildConfig.ADMOB_REWARDED_AD_UNIT_ID,
                adRequest,
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        Log.d(TAG, "Rewarded ad loaded")
                        rewardedAd = ad
                        _isAdReady.value = true
                        _isLoadingAd.value = false
                        onLoaded?.invoke()
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w(TAG, "Rewarded ad failed to load: ${error.message}")
                        rewardedAd = null
                        _isAdReady.value = false
                        _isLoadingAd.value = false
                        onFailed?.invoke(error.message)
                    }
                }
            )
        }
    }

    fun showRewardedAd(
        activity: Activity,
        userId: String?,
        onRewardEarned: () -> Unit,
        onAdFailed: (String) -> Unit,
        onAdDismissed: (rewardEarned: Boolean) -> Unit = {}
    ) {
        val activityRef = WeakReference(activity)
        mainHandler.post {
            if (!AdConsent.canRequestAds(appContext)) {
                onAdFailed("Ad consent not gathered")
                return@post
            }
            val loadedAd = rewardedAd
            if (loadedAd != null) {
                presentAd(
                    ad = loadedAd,
                    activity = activity,
                    userId = userId,
                    onRewardEarned = onRewardEarned,
                    onAdFailed = onAdFailed,
                    onAdDismissed = onAdDismissed
                )
            } else {
                // Load on demand and show right away
                _isLoadingAd.value = true
                val adRequest = AdRequest.Builder().build()
                RewardedAd.load(
                    appContext,
                    BuildConfig.ADMOB_REWARDED_AD_UNIT_ID,
                    adRequest,
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            rewardedAd = ad
                            _isAdReady.value = true
                            _isLoadingAd.value = false
                            val act = activityRef.get()
                            if (act != null && !act.isFinishing && !act.isDestroyed) {
                                presentAd(
                                    ad = ad,
                                    activity = act,
                                    userId = userId,
                                    onRewardEarned = onRewardEarned,
                                    onAdFailed = onAdFailed,
                                    onAdDismissed = onAdDismissed
                                )
                            } else {
                                onAdFailed("Screen is no longer active")
                            }
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            Log.w(TAG, "On-demand rewarded ad failed to load: ${error.message}")
                            rewardedAd = null
                            _isAdReady.value = false
                            _isLoadingAd.value = false
                            onAdFailed(error.message)
                        }
                    }
                )
            }
        }
    }

    private fun presentAd(
        ad: RewardedAd,
        activity: Activity,
        userId: String?,
        onRewardEarned: () -> Unit,
        onAdFailed: (String) -> Unit,
        onAdDismissed: (rewardEarned: Boolean) -> Unit
    ) {
        if (!userId.isNullOrBlank()) {
            val ssvOptions = ServerSideVerificationOptions.Builder()
                .setUserId(userId)
                .setCustomData(userId)
                .build()
            ad.setServerSideVerificationOptions(ssvOptions)
        }

        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                rewardedAd = null
                _isAdReady.value = false
            }

            override fun onAdDismissedFullScreenContent() {
                rewardedAd = null
                _isAdReady.value = false
                loadAd()
                onAdDismissed(earned)
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                Log.e(TAG, "Rewarded ad failed to show: ${adError.message}")
                rewardedAd = null
                _isAdReady.value = false
                loadAd()
                onAdFailed(adError.message)
            }
        }

        ad.show(activity) { _ ->
            earned = true
            onRewardEarned()
        }
    }

    companion object {
        private const val TAG = "RewardedAdManager"
        private val TEST_DEVICE_IDS = listOf("01D40A9077088504C436954C67187F95")
    }
}
