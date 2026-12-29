package com.bond.loveletter

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bond.loveletter.data.storage.AuthState
import com.bond.loveletter.data.storage.CanvasStorage
import com.bond.loveletter.di.NetworkModule
import com.bond.loveletter.monetization.AdConsent
import com.bond.loveletter.notification.FCMTokenManager
import com.bond.loveletter.ui.auth.AuthScreen
import com.bond.loveletter.ui.auth.AuthViewModel
import com.bond.loveletter.ui.auth.WaitingScreen
import com.bond.loveletter.ui.drawing.DrawingScreen
import com.bond.loveletter.ui.drawing.DrawingViewModel
import com.bond.loveletter.ui.theme.LoveLetterTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Fallback for a lost PAIR_CONNECTED push: poll quickly while the partner is most likely
// typing the code, then back off because the push normally arrives first.
private const val PAIR_STATUS_POLL_MS = 5000L
private const val PAIR_STATUS_SLOW_POLL_MS = 15000L
private const val PAIR_STATUS_FAST_POLL_WINDOW_MS = 30000L

class MainActivity : ComponentActivity() {

    private val authViewModel: AuthViewModel by viewModels()
    private val drawingViewModel: DrawingViewModel by viewModels()
    private lateinit var fcmTokenManager: FCMTokenManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        enableEdgeToEdge()

        handleNotificationIntent(intent)

        fcmTokenManager = FCMTokenManager(this)
        fcmTokenManager.requestNotificationPermission()
        NetworkModule.getBillingManager(this).startConnection()
        // Ads (WebView + SDK init) are heavy on the main thread, so wait until the first frame is drawn
        window.decorView.postDelayed({
            AdConsent.gather(this) { NetworkModule.getRewardedAdManager(this).initialize() }
        }, 1500)
        fcmTokenManager.requestFCMToken(
            onSuccess = { token ->
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        NetworkModule.getAuthRepository(this@MainActivity).updateFcmToken(token)
                        Log.d("FCM", "FCM token saved & sent to server: $token")
                    } catch (e: Exception) {
                        Log.e("FCM", "Failed to register FCM token", e)
                    }
                }
            },
            onError = { error ->
                Log.e("FCM", "Error getting FCM token", error)
            }
        )

        setContent {
            LoveLetterTheme {
                val authState by authViewModel.authState.collectAsStateWithLifecycle()
                val isAuthLoading by authViewModel.isLoading.collectAsStateWithLifecycle()
                val authErrorMessage by authViewModel.errorMessage.collectAsStateWithLifecycle()

                LaunchedEffect(authState) {
                    if (authState is AuthState.Unauthenticated) {
                        drawingViewModel.clearAll(this@MainActivity)
                    }
                }

                // AuthScreen shows errors itself, the other screens need a toast
                LaunchedEffect(authErrorMessage) {
                    val message = authErrorMessage
                    if (message != null && authState !is AuthState.Unauthenticated) {
                        Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                        authViewModel.clearError()
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when (val state = authState) {
                        is AuthState.Unauthenticated -> {
                            AuthScreen(
                                isLoading = isAuthLoading,
                                errorMessage = authErrorMessage,
                                onCreatePair = { authViewModel.createPair() },
                                onJoinPair = { code -> authViewModel.joinPair(code) },
                                onClearError = { authViewModel.clearError() },
                                modifier = Modifier.safeDrawingPadding()
                            )
                        }

                        is AuthState.WaitingForPartner -> {
                            // Polls only while the screen is visible
                            LaunchedEffect(state.pairCode) {
                                repeatOnLifecycle(Lifecycle.State.STARTED) {
                                    // Each time the screen becomes visible again the fast phase restarts
                                    val startedAt = SystemClock.elapsedRealtime()
                                    while (true) {
                                        authViewModel.refreshPairStatus()
                                        val fast = SystemClock.elapsedRealtime() - startedAt < PAIR_STATUS_FAST_POLL_WINDOW_MS
                                        delay(if (fast) PAIR_STATUS_POLL_MS else PAIR_STATUS_SLOW_POLL_MS)
                                    }
                                }
                            }

                            WaitingScreen(
                                pairCode = state.pairCode,
                                onCancelPair = { authViewModel.leavePair() },
                                modifier = Modifier.safeDrawingPadding()
                            )
                        }

                        is AuthState.Paired -> {
                            DrawingScreen(
                                drawingViewModel = drawingViewModel,
                                onDisconnectPair = { authViewModel.leavePair() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val type = intent.getStringExtra("type")
        val openArt = intent.getBooleanExtra("EXTRA_OPEN_PARTNER_DRAWING", false) ||
                intent.getStringExtra("EXTRA_OPEN_PARTNER_DRAWING") == "true"
        val openPhoto = intent.getBooleanExtra("EXTRA_OPEN_PARTNER_PHOTO", false) ||
                intent.getStringExtra("EXTRA_OPEN_PARTNER_PHOTO") == "true"
        if (openPhoto) {
            drawingViewModel.openPartnerPhoto()
            drawingViewModel.fetchLatestDrawing()
            intent.removeExtra("EXTRA_OPEN_PARTNER_PHOTO")
        } else if (type == "NEW_DRAWING" || openArt) {
            drawingViewModel.openPartnerArt()
            drawingViewModel.fetchLatestDrawing()
            intent.removeExtra("type")
            intent.removeExtra("EXTRA_OPEN_PARTNER_DRAWING")
        }
    }

    override fun onPause() {
        super.onPause()
        if (drawingViewModel.isPartnerPhotoViewOnce.value && drawingViewModel.showPartnerPhoto.value) {
            drawingViewModel.closePartnerPhoto(this)
        }
        if (authViewModel.authState.value is AuthState.Paired) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    CanvasStorage.saveHistory(this@MainActivity, drawingViewModel.getHistoryToSave())
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (authViewModel.authState.value is AuthState.Paired) {
            lifecycleScope.launch {
                try {
                    val loaded = CanvasStorage.loadHistory(this@MainActivity)
                    if (loaded.isNotEmpty()) {
                        drawingViewModel.restoreHistory(loaded)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            drawingViewModel.fetchLatestDrawing()
            drawingViewModel.refreshQuota()
            NetworkModule.getBillingManager(this).queryActivePurchases(notifyIfNone = false)
        }
    }
}
