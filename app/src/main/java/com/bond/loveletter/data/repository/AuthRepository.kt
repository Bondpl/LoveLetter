package com.bond.loveletter.data.repository

import com.bond.loveletter.util.toUserFriendlyMessage
import com.bond.loveletter.util.getStringSafe
import com.bond.loveletter.R
import com.bond.loveletter.data.model.*
import com.bond.loveletter.data.network.LoveLetterApiService
import com.bond.loveletter.data.storage.SessionManager
import com.bond.loveletter.util.AppException
import com.bond.loveletter.util.toApiException
import com.bond.loveletter.util.toAppException
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AuthRepository(
    private val apiService: LoveLetterApiService,
    private val sessionManager: SessionManager,
    private val monetizationRepository: MonetizationRepository? = null
) {

    suspend fun createPair(): Result<AnonymousAuthResponse> {
        return try {
            val (publicKey, _) = sessionManager.getOrCreateKeyPair()
            val response = apiService.registerAnonymous(
                AnonymousRegisterRequest(publicKey = publicKey, deviceId = sessionManager.getDeviceId())
            )
            if (response.isSuccessful && response.body() != null) {
                val authData = response.body()!!
                sessionManager.savePairCreated(
                    token = authData.token,
                    userId = authData.userId,
                    pairCode = authData.pairCode
                )
                // Register FCM token if already cached
                sessionManager.getFcmToken()?.let { fcmToken ->
                    updateFcmToken(fcmToken)
                }
                Result.success(authData)
            } else {
                val apiEx = response.toApiException()
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Result.failure(e.toAppException())
        }
    }

    suspend fun joinPair(pairCode: String): Result<JoinPairResponse> {
        val cleanCode = pairCode.trim()
        if (cleanCode.length != 6) {
            return Result.failure(AppException.General(getStringSafe(R.string.error_pair_code_length, "Pair code must be 6 digits")))
        }

        return try {
            val (publicKey, _) = sessionManager.getOrCreateKeyPair()
            val response = apiService.joinPair(
                JoinPairRequest(pairCode = cleanCode, publicKey = publicKey, deviceId = sessionManager.getDeviceId())
            )
            if (response.isSuccessful && response.body() != null) {
                val joinData = response.body()!!
                sessionManager.savePairJoined(
                    token = joinData.token,
                    userId = joinData.userId,
                    partnerPublicKey = joinData.partnerPublicKey,
                    pairId = joinData.pairId
                )
                // Register FCM token if already cached
                sessionManager.getFcmToken()?.let { fcmToken ->
                    updateFcmToken(fcmToken)
                }
                Result.success(joinData)
            } else {
                val apiEx = response.toApiException()
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Result.failure(e.toAppException())
        }
    }

    suspend fun checkPairStatus(): Result<PairStatusResponse> {
        return try {
            val response = apiService.getPairStatus()
            if (response.isSuccessful && response.body() != null) {
                val statusData = response.body()!!
                if (statusData.isPaired && !statusData.partnerPublicKey.isNullOrBlank()) {
                    sessionManager.updatePartnerConnected(
                        partnerPublicKey = statusData.partnerPublicKey,
                        pairId = statusData.pairId
                    )
                    if (statusData.isPro) {
                        monetizationRepository?.markProUnlocked()
                    }
                } else if (!statusData.isPaired && sessionManager.isPaired()) {
                    // Partner disconnected from the pair
                    sessionManager.clearSession()
                    monetizationRepository?.clearQuota()
                } else if (statusData.isPaired && !statusData.pairId.isNullOrBlank()) {
                    sessionManager.savePairId(statusData.pairId)
                    if (statusData.isPro) {
                        monetizationRepository?.markProUnlocked()
                    }
                }
                Result.success(statusData)
            } else {
                val apiEx = response.toApiException()
                if ((apiEx.errorCode == ApiErrorCode.NOT_IN_PAIR || apiEx.errorCode == ApiErrorCode.TOKEN_REVOKED) && sessionManager.isPaired()) {
                    sessionManager.clearSession(apiEx.toUserFriendlyMessage())
                    monetizationRepository?.clearQuota()
                }
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Result.failure(e.toAppException())
        }
    }

    // The local session is cleared only after the server confirms, otherwise the pair
    // stays active on the server and the partner is never notified.
    suspend fun leavePair(): Result<Unit> {
        Log.d(TAG, "leavePair: sending request")
        return try {
            val response = apiService.leavePair()
            Log.d(TAG, "leavePair: http=${response.code()}")
            // 401 means the token is no longer valid, so there is nothing left to leave
            if (response.isSuccessful || response.code() == 401) {
                sessionManager.clearSession()
                monetizationRepository?.clearQuota()
                Result.success(Unit)
            } else {
                val apiEx = response.toApiException()
                Log.w(TAG, "leavePair failed: http=${response.code()}, errorCode=${apiEx.errorCode}")
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "leavePair exception: ${e.javaClass.simpleName}: ${e.message}", e)
            Result.failure(e.toAppException())
        }
    }

    // Locked so that callers firing at the same time do not send the same token twice
    suspend fun updateFcmToken(token: String): Result<Unit> =
        withContext(Dispatchers.IO) { sendFcmToken(token) }

    private suspend fun sendFcmToken(token: String): Result<Unit> = fcmMutex.withLock {
        sessionManager.setFcmToken(token)
        if (sessionManager.getToken().isNullOrBlank()) {
            Log.d(TAG, "updateFcmToken: no session token yet, cached locally only")
            return@withLock Result.success(Unit)
        }
        if (token == sessionManager.getSentFcmToken()) {
            return@withLock Result.success(Unit)
        }
        Log.d(TAG, "updateFcmToken: sending request")
        try {
            val response = apiService.updateFcmToken(FcmTokenRequest(token))
            Log.d(TAG, "updateFcmToken: http=${response.code()}")
            if (response.isSuccessful) {
                sessionManager.setSentFcmToken(token)
                Result.success(Unit)
            } else {
                val apiEx = response.toApiException()
                Log.w(TAG, "updateFcmToken failed: http=${response.code()}, errorCode=${apiEx.errorCode}")
                if ((apiEx.errorCode == ApiErrorCode.NOT_IN_PAIR || apiEx.errorCode == ApiErrorCode.TOKEN_REVOKED) && sessionManager.isPaired()) {
                    sessionManager.clearSession()
                    monetizationRepository?.clearQuota()
                }
                Result.failure(apiEx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "updateFcmToken exception: ${e.javaClass.simpleName}: ${e.message}", e)
            Result.failure(e.toAppException())
        }
    }

    private companion object {
        const val TAG = "AuthRepo"
        val fcmMutex = Mutex()
    }
}
