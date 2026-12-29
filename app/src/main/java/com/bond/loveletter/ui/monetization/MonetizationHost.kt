package com.bond.loveletter.ui.monetization

import android.app.Activity
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bond.loveletter.R
import com.bond.loveletter.data.model.QuotaStatusResponse
import com.bond.loveletter.di.NetworkModule
import com.bond.loveletter.monetization.BillingUiEvent
import com.bond.loveletter.ui.drawing.DrawingViewModel
import com.bond.loveletter.util.toUserFriendlyMessage
import kotlinx.coroutines.launch

/** Visibility of the monetization sheet and whether it was opened because the quota ran out. */
@Stable
class MonetizationController {
    var isSheetVisible by mutableStateOf(false)
        private set
    var limitReached by mutableStateOf(false)
        private set

    /** Opened by the user, e.g. from the quota pill. */
    fun open() {
        limitReached = false
        isSheetVisible = true
    }

    /** Opened because a send was blocked by the quota. */
    fun openLimitReached() {
        limitReached = true
        isSheetVisible = true
    }

    fun dismiss() {
        isSheetVisible = false
        limitReached = false
    }

    internal fun clearLimitReached() {
        limitReached = false
    }
}

@Composable
fun rememberMonetizationController(): MonetizationController = remember { MonetizationController() }

/**
 * Wires the monetization sheet to billing and rewarded ads. Always keep it in the composition:
 * it also restores purchases and reacts to billing events while the sheet is hidden.
 */
@Composable
fun MonetizationHost(
    controller: MonetizationController,
    quota: QuotaStatusResponse?,
    drawingViewModel: DrawingViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val rewardedAdManager = remember { NetworkModule.getRewardedAdManager(context) }
    val billingManager = remember { NetworkModule.getBillingManager(context) }
    val proFormattedPrice by billingManager.proFormattedPrice.collectAsStateWithLifecycle()
    val isPurchasing by billingManager.isPurchasing.collectAsStateWithLifecycle()
    val isAdLoading by rewardedAdManager.isLoadingAd.collectAsStateWithLifecycle()
    var isWatchingOrClaimingAd by remember { mutableStateOf(false) }

    // Restores PRO right after pairing, without waiting for the next resume
    LaunchedEffect(billingManager) {
        billingManager.queryActivePurchases(notifyIfNone = false)
    }

    LaunchedEffect(billingManager) {
        billingManager.events.collect { event ->
            when (event) {
                is BillingUiEvent.ProUnlocked -> {
                    controller.clearLimitReached()
                    Toast.makeText(context, context.getString(R.string.pro_unlocked_toast), Toast.LENGTH_SHORT).show()
                }
                is BillingUiEvent.PurchasePending -> {
                    Toast.makeText(context, context.getString(R.string.pro_purchase_pending_toast), Toast.LENGTH_LONG).show()
                }
                is BillingUiEvent.NoPurchasesToRestore -> {
                    Toast.makeText(context, context.getString(R.string.pro_no_purchases_to_restore_toast), Toast.LENGTH_SHORT).show()
                }
                is BillingUiEvent.Error -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    if (!controller.isSheetVisible) return

    MonetizationBottomSheet(
        quota = quota,
        limitReachedTrigger = controller.limitReached,
        proFormattedPrice = proFormattedPrice,
        isWatchingOrClaimingAd = isWatchingOrClaimingAd,
        isAdLoading = isAdLoading,
        isPurchasing = isPurchasing,
        userId = drawingViewModel.getUserId(),
        onWatchAd = {
            if (quota == null || quota.canSend) {
                return@MonetizationBottomSheet
            }
            val activity = context as? Activity
            if (activity == null) {
                Toast.makeText(context, context.getString(R.string.reward_ad_failed_toast), Toast.LENGTH_SHORT).show()
                return@MonetizationBottomSheet
            }
            isWatchingOrClaimingAd = true
            rewardedAdManager.showRewardedAd(
                activity = activity,
                userId = drawingViewModel.getUserId(),
                onRewardEarned = {
                    scope.launch {
                        val rewardResult = drawingViewModel.claimAdReward()
                        isWatchingOrClaimingAd = false
                        rewardResult.onSuccess {
                            controller.dismiss()
                            Toast.makeText(
                                context,
                                context.getString(R.string.reward_ad_earned_toast),
                                Toast.LENGTH_SHORT
                            ).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.toUserFriendlyMessage(), Toast.LENGTH_LONG).show()
                        }
                    }
                },
                onAdFailed = {
                    isWatchingOrClaimingAd = false
                    Toast.makeText(
                        context,
                        context.getString(R.string.reward_ad_failed_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onAdDismissed = { earned ->
                    if (!earned) {
                        isWatchingOrClaimingAd = false
                    }
                }
            )
        },
        onBuyPro = {
            val activity = context as? Activity
            if (activity != null) {
                billingManager.launchProPurchase(
                    activity = activity,
                    unavailableErrorMessage = context.getString(R.string.pro_store_unavailable_toast)
                )
            }
        },
        onRestorePurchase = {
            billingManager.restorePurchases(
                unavailableErrorMessage = context.getString(R.string.pro_store_unavailable_toast)
            )
        },
        onDismiss = { controller.dismiss() }
    )
}
