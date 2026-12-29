package com.bond.loveletter.monetization

import com.bond.loveletter.R
import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.bond.loveletter.BuildConfig
import com.bond.loveletter.data.repository.MonetizationRepository
import com.bond.loveletter.util.toUserFriendlyMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Collections

sealed interface BillingUiEvent {
    data object ProUnlocked : BillingUiEvent
    data object PurchasePending : BillingUiEvent
    data object NoPurchasesToRestore : BillingUiEvent
    data class Error(val message: String) : BillingUiEvent
}

class BillingManager(
    context: Context,
    private val monetizationRepository: MonetizationRepository
) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val verifyingTokens = Collections.synchronizedSet(mutableSetOf<String>())

    private val _proProductDetails = MutableStateFlow<ProductDetails?>(null)
    val proProductDetails: StateFlow<ProductDetails?> = _proProductDetails.asStateFlow()

    private val _proFormattedPrice = MutableStateFlow<String?>(null)
    val proFormattedPrice: StateFlow<String?> = _proFormattedPrice.asStateFlow()

    private val _isPurchasing = MutableStateFlow(false)
    val isPurchasing: StateFlow<Boolean> = _isPurchasing.asStateFlow()

    private val _isBillingAvailable = MutableStateFlow(false)
    val isBillingAvailable: StateFlow<Boolean> = _isBillingAvailable.asStateFlow()

    private val _events = MutableSharedFlow<BillingUiEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<BillingUiEvent> = _events.asSharedFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    fun startConnection() {
        if (billingClient.isReady) {
            _isBillingAvailable.value = true
            queryProProductDetails()
            queryActivePurchases(notifyIfNone = false)
            return
        }

        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    _isBillingAvailable.value = true
                    queryProProductDetails()
                    queryActivePurchases(notifyIfNone = false)
                } else {
                    _isBillingAvailable.value = false
                    Log.w(TAG, "Billing setup failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
                }
            }

            override fun onBillingServiceDisconnected() {
                _isBillingAvailable.value = false
                Log.w(TAG, "Billing service disconnected")
            }
        })
    }

    fun queryProProductDetails(onReady: ((ProductDetails?) -> Unit)? = null) {
        if (!billingClient.isReady) {
            onReady?.invoke(null)
            return
        }

        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(BuildConfig.PRO_PRODUCT_ID)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        )

        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, queryResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = queryResult.productDetailsList.firstOrNull {
                    it.productId == BuildConfig.PRO_PRODUCT_ID
                }
                _proProductDetails.value = details
                _proFormattedPrice.value = details?.oneTimePurchaseOfferDetails?.formattedPrice
                if (details == null) {
                    Log.w(TAG, "Product ${BuildConfig.PRO_PRODUCT_ID} not returned. Unfetched=${queryResult.unfetchedProductList.size}")
                }
                onReady?.invoke(details)
            } else {
                Log.w(TAG, "queryProductDetailsAsync failed: ${billingResult.debugMessage}")
                onReady?.invoke(null)
            }
        }
    }

    fun launchProPurchase(activity: Activity, unavailableErrorMessage: String) {
        if (_isPurchasing.value) return

        val details = _proProductDetails.value
        if (details != null && billingClient.isReady) {
            launchFlowWithDetails(activity, details)
            return
        }

        _isPurchasing.value = true
        if (!billingClient.isReady) {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        _isBillingAvailable.value = true
                        queryProProductDetails { fetched ->
                            if (fetched != null) {
                                launchFlowWithDetails(activity, fetched)
                            } else {
                                _isPurchasing.value = false
                                _events.tryEmit(BillingUiEvent.Error(unavailableErrorMessage))
                            }
                        }
                    } else {
                        _isPurchasing.value = false
                        _isBillingAvailable.value = false
                        _events.tryEmit(BillingUiEvent.Error(unavailableErrorMessage))
                    }
                }

                override fun onBillingServiceDisconnected() {
                    _isPurchasing.value = false
                    _isBillingAvailable.value = false
                }
            })
        } else {
            queryProProductDetails { fetched ->
                if (fetched != null) {
                    launchFlowWithDetails(activity, fetched)
                } else {
                    _isPurchasing.value = false
                    _events.tryEmit(BillingUiEvent.Error(unavailableErrorMessage))
                }
            }
        }
    }

    private fun launchFlowWithDetails(activity: Activity, productDetails: ProductDetails) {
        val productDetailsParamsList = listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(productDetails)
                .build()
        )
        val billingFlowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(productDetailsParamsList)
            .build()

        val result = billingClient.launchBillingFlow(activity, billingFlowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _isPurchasing.value = false
            if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                queryActivePurchases(notifyIfNone = true)
            } else if (result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) {
                _events.tryEmit(
                    BillingUiEvent.Error(
                        appContext.getString(R.string.pro_store_unavailable_toast)
                    )
                )
            }
        }
    }

    fun restorePurchases(unavailableErrorMessage: String) {
        if (!billingClient.isReady) {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        _isBillingAvailable.value = true
                        queryActivePurchases(notifyIfNone = true)
                    } else {
                        _events.tryEmit(BillingUiEvent.Error(unavailableErrorMessage))
                    }
                }

                override fun onBillingServiceDisconnected() {
                    _isBillingAvailable.value = false
                }
            })
        } else {
            queryActivePurchases(notifyIfNone = true)
        }
    }

    fun queryActivePurchases(notifyIfNone: Boolean) {
        if (!billingClient.isReady) return
        if (!notifyIfNone && monetizationRepository.isProCached()) return

        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val matching = purchases.filter { it.products.contains(BuildConfig.PRO_PRODUCT_ID) }
                val purchased = matching.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                if (purchased != null) {
                    verifyPurchaseWithBackend(purchased)
                } else if (matching.any { it.purchaseState == Purchase.PurchaseState.PENDING }) {
                    _events.tryEmit(BillingUiEvent.PurchasePending)
                } else if (notifyIfNone) {
                    _events.tryEmit(BillingUiEvent.NoPurchasesToRestore)
                }
            } else if (notifyIfNone) {
                _events.tryEmit(
                    BillingUiEvent.Error(
                        appContext.getString(R.string.pro_store_unavailable_toast)
                    )
                )
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val matching = purchases?.filter { it.products.contains(BuildConfig.PRO_PRODUCT_ID) }.orEmpty()
                if (matching.isEmpty()) {
                    _isPurchasing.value = false
                    return
                }
                for (purchase in matching) {
                    when (purchase.purchaseState) {
                        Purchase.PurchaseState.PURCHASED -> verifyPurchaseWithBackend(purchase)
                        Purchase.PurchaseState.PENDING -> {
                            _isPurchasing.value = false
                            _events.tryEmit(BillingUiEvent.PurchasePending)
                        }
                        else -> {
                            _isPurchasing.value = false
                        }
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _isPurchasing.value = false
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                _isPurchasing.value = false
                queryActivePurchases(notifyIfNone = true)
            }
            else -> {
                _isPurchasing.value = false
                _events.tryEmit(
                    BillingUiEvent.Error(
                        appContext.getString(R.string.pro_store_unavailable_toast)
                    )
                )
            }
        }
    }

    private fun verifyPurchaseWithBackend(purchase: Purchase) {
        val token = purchase.purchaseToken
        if (!verifyingTokens.add(token)) {
            return
        }

        _isPurchasing.value = true
        scope.launch(Dispatchers.IO) {
            try {
                val result = monetizationRepository.verifyPurchase(
                    purchaseToken = token,
                    productId = BuildConfig.PRO_PRODUCT_ID
                )
                result.onSuccess { response ->
                    if (response.isPro) {
                        _events.tryEmit(BillingUiEvent.ProUnlocked)
                    } else {
                        _events.tryEmit(BillingUiEvent.Error(appContext.getString(R.string.error_invalid_purchase)))
                    }
                }.onFailure { error ->
                    _events.tryEmit(BillingUiEvent.Error(error.toUserFriendlyMessage()))
                }
            } finally {
                verifyingTokens.remove(token)
                _isPurchasing.value = false
            }
        }
    }

    companion object {
        private const val TAG = "BillingManager"
    }
}
