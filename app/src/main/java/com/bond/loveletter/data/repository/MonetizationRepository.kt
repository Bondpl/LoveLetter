package com.bond.loveletter.data.repository

import android.util.Log
import com.bond.loveletter.util.getStringSafe
import com.bond.loveletter.R
import com.bond.loveletter.data.model.ApiErrorCode
import com.bond.loveletter.data.model.QuotaStatusResponse
import com.bond.loveletter.data.model.VerifyPurchaseRequest
import com.bond.loveletter.data.model.VerifyPurchaseResponse
import com.bond.loveletter.data.network.LoveLetterApiService
import com.bond.loveletter.data.storage.SessionManager
import com.bond.loveletter.util.AppException
import com.bond.loveletter.util.toApiException
import com.bond.loveletter.util.toAppException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class MonetizationRepository(
    private val apiService: LoveLetterApiService,
    private val sessionManager: SessionManager
) {
    private val _quota = MutableStateFlow<QuotaStatusResponse?>(null)
    val quota: StateFlow<QuotaStatusResponse?> = _quota.asStateFlow()

    private val _isLoadingQuota = MutableStateFlow(false)
    val isLoadingQuota: StateFlow<Boolean> = _isLoadingQuota.asStateFlow()

    fun isProCached(): Boolean = _quota.value?.isPro ?: sessionManager.isPro()

    fun updateQuota(quotaStatus: QuotaStatusResponse) {
        _quota.value = quotaStatus
        sessionManager.setProStatus(quotaStatus.isPro)
    }

    fun markProUnlocked() {
        sessionManager.setProStatus(true)
        _quota.update { current ->
            current?.copy(isPro = true, canSend = true)
        }
    }

    fun clearQuota() {
        _quota.value = null
        sessionManager.setProStatus(false)
    }

    // getToken() reads the Keystore, so this must stay off the main thread
    suspend fun refreshQuota(): Result<QuotaStatusResponse> =
        withContext(Dispatchers.IO) { fetchQuota() }

    private suspend fun fetchQuota(): Result<QuotaStatusResponse> {
        if (sessionManager.getToken().isNullOrBlank() || !sessionManager.isPaired()) {
            Log.w(TAG, "refreshQuota skipped: tokenBlank=${sessionManager.getToken().isNullOrBlank()}, isPaired=${sessionManager.isPaired()}")
            return Result.failure(AppException.General(getStringSafe(R.string.error_not_in_pair, "You are not in an active pair. Your partner has disconnected.")))
        }
        _isLoadingQuota.value = true
        return try {
            val response = apiService.getQuota()
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                Log.d(TAG, "refreshQuota ok: freeRemaining=${body.freeRemaining}, adCredits=${body.adCredits}, isPro=${body.isPro}")
                updateQuota(body)
                Result.success(body)
            } else {
                val apiEx = response.toApiException()
                Log.w(TAG, "refreshQuota failed: http=${response.code()}, errorCode=${apiEx.errorCode}, body=${response.body()}")
                handleAuthErrors(apiEx)
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "refreshQuota exception: ${e.javaClass.simpleName}: ${e.message}")
            Result.failure(e.toAppException())
        } finally {
            _isLoadingQuota.value = false
        }
    }

    suspend fun claimAdReward(): Result<QuotaStatusResponse> {
        return try {
            val previousCredits = _quota.value?.adCredits ?: 0
            val response = apiService.claimAdReward()
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                updateQuota(body.quota)
                Result.success(body.quota)
            } else {
                val apiEx = response.toApiException()
                if (apiEx.errorCode == ApiErrorCode.SSV_REQUIRED) {
                    // The credit is granted by Google's callback to the server, which can take a while
                    for (waitMs in SSV_POLL_DELAYS_MS) {
                        delay(waitMs)
                        val refreshed = refreshQuota()
                        val latest = refreshed.getOrNull()
                        if (latest != null && (latest.adCredits > previousCredits || latest.canSend)) {
                            return Result.success(latest)
                        }
                    }
                    return Result.failure(
                        AppException.General(
                            getStringSafe(
                                R.string.error_reward_pending,
                                "Your reward has not arrived yet. Check again in a moment."
                            )
                        )
                    )
                }
                handleAuthErrors(apiEx)
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Result.failure(e.toAppException())
        }
    }

    suspend fun verifyPurchase(
        purchaseToken: String,
        productId: String
    ): Result<VerifyPurchaseResponse> {
        return try {
            val response = apiService.verifyPurchase(
                VerifyPurchaseRequest(
                    purchaseToken = purchaseToken,
                    productId = productId
                )
            )
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                Log.d(TAG, "verifyPurchase ok: http=${response.code()}, isPro=${body.isPro}")
                if (body.isPro) {
                    markProUnlocked()
                    refreshQuota()
                }
                Result.success(body)
            } else {
                val apiEx = response.toApiException()
                Log.w(TAG, "verifyPurchase failed: http=${response.code()}, errorCode=${apiEx.errorCode}")
                handleAuthErrors(apiEx)
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "verifyPurchase exception: ${e.javaClass.simpleName}: ${e.message}")
            Result.failure(e.toAppException())
        }
    }

    private companion object {
        const val TAG = "QuotaRefresh"
        val SSV_POLL_DELAYS_MS = longArrayOf(1000L, 2000L, 2000L, 3000L, 4000L)
    }

    private fun handleAuthErrors(apiEx: AppException.Api) {
        if ((apiEx.errorCode == ApiErrorCode.NOT_IN_PAIR || apiEx.errorCode == ApiErrorCode.TOKEN_REVOKED) &&
            sessionManager.isPaired()
        ) {
            sessionManager.clearSession(getStringSafe(R.string.error_not_in_pair, "You are not in an active pair. Your partner has disconnected."))
            clearQuota()
        }
    }
}
