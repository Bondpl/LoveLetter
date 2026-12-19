package com.bond.loveletter

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.bond.loveletter.data.model.ApiErrorCode
import com.bond.loveletter.data.storage.AuthState
import com.bond.loveletter.data.storage.CanvasStorage
import com.bond.loveletter.di.NetworkModule
import com.bond.loveletter.monetization.AdConsent
import com.bond.loveletter.monetization.BillingUiEvent
import com.bond.loveletter.notification.DrawingUpdateBus
import com.bond.loveletter.notification.FCMTokenManager
import com.bond.loveletter.ui.auth.AuthScreen
import com.bond.loveletter.ui.auth.AuthViewModel
import com.bond.loveletter.ui.auth.WaitingScreen
import com.bond.loveletter.ui.drawing.CanvasControls
import com.bond.loveletter.ui.drawing.DrawingAction
import com.bond.loveletter.ui.drawing.DrawingCanvas
import com.bond.loveletter.ui.drawing.DrawingViewModel
import com.bond.loveletter.ui.drawing.flattenedColors
import com.bond.loveletter.ui.monetization.MonetizationBottomSheet
import com.bond.loveletter.ui.theme.LoveLetterTheme
import com.bond.loveletter.util.AppException
import com.bond.loveletter.util.ImageCompressor
import com.bond.loveletter.util.saveImageToGallery
import com.bond.loveletter.util.savePhotoToGallery
import com.bond.loveletter.util.toPngByteArray
import com.bond.loveletter.util.toUserFriendlyMessage
import com.bond.loveletter.widget.LoveLetterWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
                            WaitingScreen(
                                pairCode = state.pairCode,
                                onCancelPair = { authViewModel.leavePair() },
                                modifier = Modifier.safeDrawingPadding()
                            )
                        }

                        is AuthState.Paired -> {
                            DrawingMainScreen(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrawingMainScreen(
    drawingViewModel: DrawingViewModel,
    onDisconnectPair: () -> Unit
) {
    val state by drawingViewModel.state.collectAsStateWithLifecycle()
    val isSending by drawingViewModel.isSending.collectAsStateWithLifecycle()
    val isFetching by drawingViewModel.isFetching.collectAsStateWithLifecycle()
    val downloadedImage by drawingViewModel.downloadedImage.collectAsStateWithLifecycle()
    val partnerPhoto by drawingViewModel.partnerPhoto.collectAsStateWithLifecycle()
    val isPartnerPhotoViewOnce by drawingViewModel.isPartnerPhotoViewOnce.collectAsStateWithLifecycle()
    val showPartnerDrawingDialog by drawingViewModel.showPartnerArt.collectAsStateWithLifecycle()
    val showPartnerPhotoDialog by drawingViewModel.showPartnerPhoto.collectAsStateWithLifecycle()
    val isSendingPhoto by drawingViewModel.isSendingPhoto.collectAsStateWithLifecycle()
    val canUndo by drawingViewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by drawingViewModel.canRedo.collectAsStateWithLifecycle()
    val quota by drawingViewModel.quota.collectAsStateWithLifecycle()
    val graphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val rewardedAdManager = remember { NetworkModule.getRewardedAdManager(context) }
    val billingManager = remember { NetworkModule.getBillingManager(context) }
    val proFormattedPrice by billingManager.proFormattedPrice.collectAsStateWithLifecycle()
    val isPurchasing by billingManager.isPurchasing.collectAsStateWithLifecycle()
    val isAdLoading by rewardedAdManager.isLoadingAd.collectAsStateWithLifecycle()

    var showMonetizationSheet by remember { mutableStateOf(false) }
    var limitReachedTrigger by remember { mutableStateOf(false) }
    var isWatchingOrClaimingAd by remember { mutableStateOf(false) }

    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    val exitToastMessage = stringResource(R.string.press_back_again_to_exit)

    BackHandler(enabled = true) {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastBackPressTime < 2000L) {
            (context as? ComponentActivity)?.finish()
        } else {
            lastBackPressTime = currentTime
            Toast.makeText(context, exitToastMessage, Toast.LENGTH_SHORT).show()
        }
    }

    var showDisconnectDialog by remember { mutableStateOf(false) }

    val partnerBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, downloadedImage) {
        value = withContext(Dispatchers.Default) {
            downloadedImage?.let { bytes ->
                try {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    val partnerPhotoBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, partnerPhoto) {
        value = withContext(Dispatchers.Default) {
            partnerPhoto?.let { bytes ->
                try {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    var pendingPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingPhotoBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var isPreviewPhotoViewOnce by remember { mutableStateOf(false) }
    var showPhotoPreviewDialog by remember { mutableStateOf(false) }
    var isProcessingPhoto by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isProcessingPhoto = true
                try {
                    val compressedBytes = withContext(Dispatchers.IO) {
                        ImageCompressor.processAndCompressImage(context.applicationContext, uri)
                    }
                    val bitmap = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(compressedBytes, 0, compressedBytes.size)?.asImageBitmap()
                    }
                    if (bitmap != null) {
                        pendingPhotoBytes = compressedBytes
                        pendingPhotoBitmap = bitmap
                        isPreviewPhotoViewOnce = false
                        showPhotoPreviewDialog = true
                    } else {
                        Toast.makeText(context, context.getString(R.string.toast_failed_decode_photo), Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, context.getString(R.string.toast_failed_process_photo), Toast.LENGTH_LONG).show()
                } finally {
                    isProcessingPhoto = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        drawingViewModel.loadSavedHistory(context)
        drawingViewModel.loadCachedImage(context)
        drawingViewModel.fetchLatestDrawing()
        drawingViewModel.refreshQuota()
        // Restores PRO right after pairing, without waiting for the next resume
        billingManager.queryActivePurchases(notifyIfNone = false)
    }

    LaunchedEffect(billingManager) {
        billingManager.events.collect { event ->
            when (event) {
                is BillingUiEvent.ProUnlocked -> {
                    limitReachedTrigger = false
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

    LaunchedEffect(downloadedImage) {
        downloadedImage?.let { bytes ->
            LoveLetterWidget.updateWidgetImage(context, bytes)
        }
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text(stringResource(R.string.dialog_disconnect_title)) },
            text = { Text(stringResource(R.string.dialog_disconnect_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnectDialog = false
                        onDisconnectPair()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.topbar_btn_disconnect))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (showPartnerDrawingDialog) {
        Dialog(
            onDismissRequest = { drawingViewModel.closePartnerArt() },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black.copy(alpha = 0.94f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.dialog_partner_art_title),
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (downloadedImage != null) {
                                IconButton(
                                    onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            val success = saveImageToGallery(context, downloadedImage!!)
                                            withContext(Dispatchers.Main) {
                                                Toast.makeText(
                                                    context,
                                                    if (success) context.getString(R.string.toast_drawing_saved_gallery) else context.getString(R.string.toast_drawing_save_failed),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .size(38.dp)
                                        .background(Color.White.copy(alpha = 0.15f), CircleShape)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.outline_download_24),
                                        contentDescription = stringResource(R.string.cd_download_to_phone),
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            TextButton(onClick = { drawingViewModel.closePartnerArt() }) {
                                Text(stringResource(R.string.btn_close), color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val currentDrawing = partnerBitmap
                    if (currentDrawing != null) {
                        val imageAspectRatio = remember(currentDrawing) {
                            if (currentDrawing.height > 0) {
                                currentDrawing.width.toFloat() / currentDrawing.height.toFloat()
                            } else 1f
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            val containerAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else 1f
                            val imageModifier = if (containerAspect > imageAspectRatio) {
                                Modifier
                                    .fillMaxHeight()
                                    .width(maxHeight * imageAspectRatio)
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .height(maxWidth / imageAspectRatio)
                            }

                            Box(
                                modifier = imageModifier
                                    .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                                    .padding(1.5.dp)
                                    .clip(RoundedCornerShape(18.5.dp))
                                    .background(Color.White)
                            ) {
                                Image(
                                    bitmap = currentDrawing,
                                    contentDescription = stringResource(R.string.cd_full_screen_partner_drawing),
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = stringResource(R.string.dialog_loading_drawing),
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = { drawingViewModel.closePartnerArt() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.dialog_btn_back_to_canvas))
                    }
                }
            }
        }
    }

    if (showPartnerPhotoDialog) {
        Dialog(
            onDismissRequest = { drawingViewModel.closePartnerPhoto(context) },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                securePolicy = if (isPartnerPhotoViewOnce) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit
            )
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black.copy(alpha = 0.94f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.dialog_partner_photo_title),
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (isPartnerPhotoViewOnce) {
                                Text(
                                    text = stringResource(R.string.dialog_partner_photo_view_once_subtitle),
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!isPartnerPhotoViewOnce && partnerPhoto != null) {
                                IconButton(
                                    onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            val success = savePhotoToGallery(context, partnerPhoto!!)
                                            withContext(Dispatchers.Main) {
                                                Toast.makeText(
                                                    context,
                                                    if (success) context.getString(R.string.toast_photo_saved_gallery) else context.getString(R.string.toast_photo_save_failed),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .size(38.dp)
                                        .background(Color.White.copy(alpha = 0.15f), CircleShape)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.outline_download_24),
                                        contentDescription = stringResource(R.string.cd_download_photo_to_phone),
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            TextButton(onClick = { drawingViewModel.closePartnerPhoto(context) }) {
                                Text(stringResource(R.string.btn_close), color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val currentPhoto = partnerPhotoBitmap
                    if (currentPhoto != null) {
                        val photoAspectRatio = remember(currentPhoto) {
                            if (currentPhoto.height > 0) {
                                currentPhoto.width.toFloat() / currentPhoto.height.toFloat()
                            } else 1f
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            val containerAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else 1f
                            val imageModifier = if (containerAspect > photoAspectRatio) {
                                Modifier
                                    .fillMaxHeight()
                                    .width(maxHeight * photoAspectRatio)
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .height(maxWidth / photoAspectRatio)
                            }

                            Box(
                                modifier = imageModifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                            ) {
                                Image(
                                    bitmap = currentPhoto,
                                    contentDescription = stringResource(R.string.cd_full_screen_partner_photo),
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = stringResource(R.string.dialog_loading_photo),
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = { drawingViewModel.closePartnerPhoto(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.dialog_btn_back_to_canvas))
                    }
                }
            }
        }
    }

    if (showPhotoPreviewDialog && pendingPhotoBitmap != null) {
        Dialog(
            onDismissRequest = {
                if (!isSendingPhoto) {
                    showPhotoPreviewDialog = false
                    pendingPhotoBitmap = null
                    pendingPhotoBytes = null
                }
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black.copy(alpha = 0.94f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.dialog_photo_preview_title),
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(
                            onClick = {
                                if (!isSendingPhoto) {
                                    showPhotoPreviewDialog = false
                                    pendingPhotoBitmap = null
                                    pendingPhotoBytes = null
                                }
                            },
                            enabled = !isSendingPhoto
                        ) {
                            Text(stringResource(R.string.btn_cancel), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val previewBitmap = pendingPhotoBitmap!!
                    val photoAspectRatio = remember(previewBitmap) {
                        if (previewBitmap.height > 0) {
                            previewBitmap.width.toFloat() / previewBitmap.height.toFloat()
                        } else 1f
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        val containerAspect = maxWidth / maxHeight
                        val imageModifier = if (containerAspect > photoAspectRatio) {
                            Modifier
                                .fillMaxHeight()
                                .width(maxHeight * photoAspectRatio)
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .height(maxWidth / photoAspectRatio)
                        }

                        Box(
                            modifier = imageModifier
                                .clip(RoundedCornerShape(20.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                        ) {
                            Image(
                                bitmap = previewBitmap,
                                contentDescription = stringResource(R.string.cd_photo_preview),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // View Once Toggle Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isPreviewPhotoViewOnce)
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                else
                                    Color.White.copy(alpha = 0.08f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (isPreviewPhotoViewOnce)
                                    MaterialTheme.colorScheme.primary
                                else
                                    Color.White.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable(enabled = !isSendingPhoto) {
                                isPreviewPhotoViewOnce = !isPreviewPhotoViewOnce
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isPreviewPhotoViewOnce)
                                            MaterialTheme.colorScheme.primary
                                         else
                                            Color.White.copy(alpha = 0.2f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "①",
                                    color = if (isPreviewPhotoViewOnce)
                                        MaterialTheme.colorScheme.onPrimary
                                    else
                                        Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column {
                                Text(
                                    text = stringResource(R.string.dialog_photo_preview_view_once_title),
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (isPreviewPhotoViewOnce)
                                        stringResource(R.string.dialog_photo_preview_view_once_desc_on)
                                    else
                                        stringResource(R.string.dialog_photo_preview_view_once_desc_off),
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Switch(
                            checked = isPreviewPhotoViewOnce,
                            onCheckedChange = { isPreviewPhotoViewOnce = it },
                            enabled = !isSendingPhoto
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showPhotoPreviewDialog = false
                                pendingPhotoBitmap = null
                                pendingPhotoBytes = null
                            },
                            enabled = !isSendingPhoto,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Text(stringResource(R.string.btn_cancel))
                        }

                        Button(
                            onClick = {
                                val currentQuota = quota
                                if (currentQuota != null && !currentQuota.canSend) {
                                    limitReachedTrigger = true
                                    showMonetizationSheet = true
                                    return@Button
                                }
                                val bytes = pendingPhotoBytes
                                val isOnce = isPreviewPhotoViewOnce
                                if (bytes != null) {
                                    scope.launch {
                                        val result = drawingViewModel.uploadPhoto(bytes, isViewOnce = isOnce)
                                        result.onSuccess {
                                            showPhotoPreviewDialog = false
                                            pendingPhotoBitmap = null
                                            pendingPhotoBytes = null
                                            Toast.makeText(
                                                context,
                                                if (isOnce) context.getString(R.string.toast_view_once_photo_sent) else context.getString(R.string.toast_photo_sent),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        result.onFailure { error ->
                                            if (error is AppException.Api && error.errorCode == ApiErrorCode.QUOTA_EXCEEDED) {
                                                limitReachedTrigger = true
                                                showMonetizationSheet = true
                                            } else {
                                                val msg = error.toUserFriendlyMessage()
                                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                }
                            },
                            enabled = !isSendingPhoto,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            if (isSendingPhoto) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.canvas_sending), fontWeight = FontWeight.Bold)
                            } else {
                                Text(
                                    text = stringResource(R.string.dialog_photo_preview_btn_send),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMonetizationSheet) {
        MonetizationBottomSheet(
            quota = quota,
            limitReachedTrigger = limitReachedTrigger,
            proFormattedPrice = proFormattedPrice,
            isWatchingOrClaimingAd = isWatchingOrClaimingAd,
            isAdLoading = isAdLoading,
            isPurchasing = isPurchasing,
            onWatchAd = {
                if (quota == null || quota?.canSend == true) {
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
                                limitReachedTrigger = false
                                showMonetizationSheet = false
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
            onDismiss = {
                showMonetizationSheet = false
                limitReachedTrigger = false
            }
        )
    }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val currentQuota = quota
                    if (currentQuota != null) {
                        val isPro = currentQuota.isPro
                        val totalLeft = currentQuota.freeRemaining + currentQuota.adCredits
                        val pillContainerColor = when {
                            isPro -> MaterialTheme.colorScheme.primaryContainer
                            totalLeft > 0 -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.errorContainer
                        }
                        val pillContentColor = when {
                            isPro -> MaterialTheme.colorScheme.onPrimaryContainer
                            totalLeft > 0 -> MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.onErrorContainer
                        }
                        val pillText = when {
                            isPro -> stringResource(R.string.pro_badge_short)
                            totalLeft > 0 -> stringResource(R.string.quota_pill_remaining, totalLeft)
                            else -> stringResource(R.string.quota_pill_empty)
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = pillContainerColor,
                            modifier = Modifier.clickable {
                                limitReachedTrigger = false
                                showMonetizationSheet = true
                            }
                        ) {
                            Text(
                                text = pillText,
                                color = pillContentColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (partnerBitmap != null) {
                            FilledTonalButton(
                                onClick = { drawingViewModel.openPartnerArt() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.topbar_partners_art),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        if (partnerPhotoBitmap != null) {
                            FilledTonalButton(
                                onClick = { drawingViewModel.openPartnerPhoto() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = if (isPartnerPhotoViewOnce) stringResource(R.string.topbar_partners_photo_view_once) else stringResource(R.string.topbar_partners_photo),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = if (isPartnerPhotoViewOnce) MaterialTheme.colorScheme.primary else Color.Unspecified
                                )
                            }
                        }
                    }

                    if (isFetching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    }

                    TextButton(
                        onClick = { showDisconnectDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(
                            text = stringResource(R.string.topbar_btn_disconnect),
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // DrawingCanvas has 100% of the remaining vertical space â€” NO cards pushing or resizing it!
            DrawingCanvas(
                paths = state.paths,
                currentPath = state.currentPath,
                onAction = drawingViewModel::onAction,
                backgroundColor = state.backgroundColor,
                graphicsLayer = graphicsLayer,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )

            CanvasControls(
                selectedColor = state.selectedColor,
                colors = flattenedColors,
                onSelectColor = { drawingViewModel.onAction(DrawingAction.OnSelectColor(it)) },
                onClearCanvas = { drawingViewModel.onAction(DrawingAction.OnClearCanvasClick) },
                onSendAction = {
                    if (isSending) return@CanvasControls
                    val currentQuota = quota
                    if (currentQuota != null && !currentQuota.canSend) {
                        limitReachedTrigger = true
                        showMonetizationSheet = true
                        return@CanvasControls
                    }
                    scope.launch {
                        val imageBitmap = graphicsLayer.toImageBitmap()
                        val pngByteArray = withContext(Dispatchers.Default) {
                            imageBitmap.toPngByteArray()
                        }
                        val result = drawingViewModel.uploadDrawing(pngByteArray)
                        result.onSuccess {
                            Toast.makeText(context, context.getString(R.string.toast_drawing_sent), Toast.LENGTH_SHORT).show()
                        }
                        result.onFailure { error ->
                            if (error is AppException.Api && error.errorCode == ApiErrorCode.QUOTA_EXCEEDED) {
                                limitReachedTrigger = true
                                showMonetizationSheet = true
                            } else {
                                val msg = error.toUserFriendlyMessage()
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                },
                onUndo = { drawingViewModel.onAction(DrawingAction.OnUndo) },
                onRedo = { drawingViewModel.onAction(DrawingAction.OnRedo) },
                canUndo = canUndo,
                canRedo = canRedo,
                onFill = { drawingViewModel.onAction(DrawingAction.OnFill(it)) },
                onSetBrushType = { drawingViewModel.onAction(DrawingAction.OnSetBrushType(it)) },
                onSetBrushLevel = { level ->
                    val size = when(level) { 1 -> 6f; 2 -> 20f; 3 -> 40f; else -> 80f }
                    drawingViewModel.onAction(DrawingAction.OnSetBrushSize(size))
                },
                brushThickness = state.brushThickness,
                currentBrushType = state.brushType,
                isSending = isSending,
                onPickPhoto = {
                    photoPickerLauncher.launch("image/*")
                },
                isSendingPhoto = isSendingPhoto || isProcessingPhoto,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
