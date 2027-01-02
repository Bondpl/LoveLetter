package com.bond.loveletter.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ApiErrorCode {
    VALIDATION_ERROR,
    INVALID_INPUT,
    UNAUTHORIZED,
    TOKEN_REVOKED,
    FORBIDDEN,
    NOT_IN_PAIR,
    PAIR_NOT_FOUND,
    PAIR_FULL,
    PAIR_RACE_CONDITION,
    PAIR_GENERATION_FAILED,
    DRAWING_NOT_FOUND,
    INVALID_FILE_KEY,
    FILE_NOT_FOUND,
    FILE_TOO_LARGE,
    QUOTA_EXCEEDED,
    AD_REWARD_COOLDOWN,
    AD_REWARD_LIMIT_REACHED,
    SSV_REQUIRED,
    INVALID_PURCHASE,
    PURCHASE_VERIFICATION_FAILED,
    BILLING_NOT_CONFIGURED,
    FCM_TOKEN_REQUIRED,
    RATE_LIMIT_EXCEEDED,
    INTERNAL_ERROR,
    UNKNOWN
}

@Serializable
data class MessageResponse(
    @SerialName("message") val message: String
)

@Serializable
data class ApiErrorDetails(
    @SerialName("quota") val quota: QuotaStatusResponse? = null
)

@Serializable
data class ApiErrorResponse(
    @SerialName("code") val code: String? = null,
    @SerialName("error") val error: String? = null,
    @SerialName("status") val status: Int? = null,
    @SerialName("details") val details: ApiErrorDetails? = null
) {
    val apiErrorCode: ApiErrorCode
        get() = code?.let {
            try {
                ApiErrorCode.valueOf(it)
            } catch (_: Exception) {
                ApiErrorCode.UNKNOWN
            }
        } ?: ApiErrorCode.UNKNOWN
}

@Serializable
data class AnonymousRegisterRequest(
    @SerialName("publicKey") val publicKey: String,
    @SerialName("deviceId") val deviceId: String
)

@Serializable
data class AnonymousAuthResponse(
    @SerialName("token") val token: String,
    @SerialName("pairCode") val pairCode: String,
    @SerialName("userId") val userId: String
)

@Serializable
data class JoinPairRequest(
    @SerialName("pairCode") val pairCode: String,
    @SerialName("publicKey") val publicKey: String,
    @SerialName("deviceId") val deviceId: String
)

@Serializable
data class JoinPairResponse(
    @SerialName("token") val token: String,
    @SerialName("pairId") val pairId: String,
    @SerialName("userId") val userId: String,
    @SerialName("partnerPublicKey") val partnerPublicKey: String
)

@Serializable
data class PairStatusResponse(
    @SerialName("isPaired") val isPaired: Boolean,
    @SerialName("partnerPublicKey") val partnerPublicKey: String? = null,
    @SerialName("pairId") val pairId: String? = null,
    @SerialName("isPro") val isPro: Boolean = false
)

@Serializable
data class QuotaStatusResponse(
    @SerialName("isPro") val isPro: Boolean,
    @SerialName("dailyFreeLimit") val dailyFreeLimit: Int,
    @SerialName("dailyFreeUsed") val dailyFreeUsed: Int,
    @SerialName("freeRemaining") val freeRemaining: Int,
    @SerialName("adCredits") val adCredits: Int,
    @SerialName("canSend") val canSend: Boolean,
    @SerialName("nextFreeResetAt") val nextFreeResetAt: String
)

@Serializable
data class AdRewardResponse(
    @SerialName("message") val message: String,
    @SerialName("quota") val quota: QuotaStatusResponse
)

@Serializable
data class VerifyPurchaseRequest(
    @SerialName("purchaseToken") val purchaseToken: String,
    @SerialName("productId") val productId: String
)

@Serializable
data class VerifyPurchaseResponse(
    @SerialName("isPro") val isPro: Boolean,
    @SerialName("productId") val productId: String,
    @SerialName("pairId") val pairId: String
)

@Serializable
data class FcmTokenRequest(
    @SerialName("fcmToken") val fcmToken: String
)

@Serializable
data class PresignedUrlResponse(
    @SerialName("S3URL") val s3Url: String,
    @SerialName("filekey") val fileKey: String
)

@Serializable
data class ConfirmDrawingRequest(
    @SerialName("filekey") val fileKey: String,
    @SerialName("iv") val iv: String
)

@Serializable
data class ConfirmDrawingResponse(
    @SerialName("message") val message: String,
    @SerialName("quota") val quota: QuotaStatusResponse? = null
)

@Serializable
data class DrawingData(
    @SerialName("imageUrl") val imageUrl: String,
    @SerialName("iv") val iv: String
)

@Serializable
data class GetDrawingResponse(
    @SerialName("drawingUrl") val drawingUrl: DrawingData
)
