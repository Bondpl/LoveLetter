package com.bond.loveletter

import com.bond.loveletter.data.crypto.CryptoManager
import com.bond.loveletter.data.network.LoveLetterApiService
import com.bond.loveletter.data.repository.AuthRepository
import com.bond.loveletter.data.repository.DrawingRepository
import com.bond.loveletter.data.repository.MonetizationRepository
import com.bond.loveletter.data.storage.SessionManager
import com.bond.loveletter.util.AppException
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException

/**
 * Clearing the session deletes the encryption keys and cannot be undone, so it must
 * happen when the server says the pair is gone and must not happen on other errors.
 */
class PairDisconnectedTest {

    private val api = mockk<LoveLetterApiService>()
    private val monetization = mockk<MonetizationRepository>(relaxed = true)
    private val session = mockk<SessionManager>(relaxed = true).also {
        val mine = CryptoManager.generateKeyPair()
        val partner = CryptoManager.generateKeyPair()
        every { it.getMyPrivateKey() } returns mine.privateKeyBase64
        every { it.getPartnerPublicKey() } returns partner.publicKeyBase64
        every { it.getToken() } returns "jwt"
        every { it.isPaired() } returns true
    }

    private val drawings = DrawingRepository(api, session, monetization)
    private val auth = AuthRepository(api, session, monetization)

    private fun <T> error(status: Int, code: String): Response<T> = Response.error(
        status,
        """{"code":"$code","error":"test","status":$status}"""
            .toResponseBody("application/json".toMediaTypeOrNull())
    )

    private fun assertSessionCleared() {
        verify(exactly = 1) { session.clearSession(any()) }
        verify(exactly = 1) { monetization.clearQuota() }
    }

    private fun assertSessionKept() {
        verify(exactly = 0) { session.clearSession(any()) }
        verify(exactly = 0) { monetization.clearQuota() }
    }

    @Test
    fun whenSendingReturnsNotInPair_thenSessionIsCleared() = runBlocking {
        coEvery { api.getPresignedUploadUrl() } returns error(403, "NOT_IN_PAIR")

        val result = drawings.sendDrawing(byteArrayOf(1, 2, 3))

        assertTrue(result.exceptionOrNull() is AppException.PartnerDisconnected)
        assertSessionCleared()
    }

    @Test
    fun whenFetchingReturnsNotInPair_thenSessionIsCleared() = runBlocking {
        coEvery { api.getLatestDrawing() } returns error(403, "NOT_IN_PAIR")

        val result = drawings.getLatestDrawing()

        assertTrue(result.exceptionOrNull() is AppException.PartnerDisconnected)
        assertSessionCleared()
    }

    @Test
    fun whenSendingFailsWithServerError_thenSessionIsKept() = runBlocking {
        coEvery { api.getPresignedUploadUrl() } returns error(500, "INTERNAL_ERROR")

        val result = drawings.sendDrawing(byteArrayOf(1, 2, 3))

        assertTrue(result.isFailure)
        assertSessionKept()
    }

    @Test
    fun whenThereIsNoNetwork_thenSessionIsKept() = runBlocking {
        coEvery { api.getPresignedUploadUrl() } throws IOException("Network is unreachable")
        coEvery { api.getLatestDrawing() } throws IOException("Network is unreachable")

        assertTrue(drawings.sendDrawing(byteArrayOf(1)).isFailure)
        assertTrue(drawings.getLatestDrawing().isFailure)

        assertSessionKept()
    }

    @Test
    fun whenFcmTokenUpdateReturnsNotInPair_thenSessionIsCleared() = runBlocking {
        coEvery { api.updateFcmToken(any()) } returns error(403, "NOT_IN_PAIR")

        auth.updateFcmToken("fcm")

        assertSessionCleared()
    }

    @Test
    fun whenStillWaitingForPartner_thenNotInPairKeepsSession() = runBlocking {
        every { session.isPaired() } returns false
        coEvery { api.updateFcmToken(any()) } returns error(403, "NOT_IN_PAIR")

        auth.updateFcmToken("fcm")

        assertSessionKept()
    }

    @Test
    fun whenLeavingPairFailsOnServer_thenSessionIsKept() = runBlocking {
        coEvery { api.leavePair() } returns error(500, "INTERNAL_ERROR")

        assertTrue(auth.leavePair().isFailure)

        assertSessionKept()
    }
}
