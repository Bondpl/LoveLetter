package com.bond.loveletter.ui.drawing

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bond.loveletter.R
import com.bond.loveletter.data.model.ApiErrorCode
import com.bond.loveletter.ui.common.rememberDecodedBitmap
import com.bond.loveletter.ui.dialogs.DisconnectDialog
import com.bond.loveletter.ui.monetization.MonetizationHost
import com.bond.loveletter.ui.monetization.rememberMonetizationController
import com.bond.loveletter.ui.partner.PartnerArtDialog
import com.bond.loveletter.ui.partner.PartnerPhotoDialog
import com.bond.loveletter.ui.photo.PhotoPreviewDialog
import com.bond.loveletter.ui.photo.rememberPhotoPicker
import com.bond.loveletter.util.AppException
import com.bond.loveletter.util.toPngByteArray
import com.bond.loveletter.util.toUserFriendlyMessage
import com.bond.loveletter.widget.LoveLetterWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EXIT_CONFIRM_WINDOW_MS = 2000L

@Composable
fun DrawingScreen(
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

    val monetization = rememberMonetizationController()
    val photoPicker = rememberPhotoPicker()
    val partnerBitmap by rememberDecodedBitmap(downloadedImage)
    val partnerPhotoBitmap by rememberDecodedBitmap(partnerPhoto)

    var showDisconnectDialog by remember { mutableStateOf(false) }
    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    val exitToastMessage = stringResource(R.string.press_back_again_to_exit)

    BackHandler(enabled = true) {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastBackPressTime < EXIT_CONFIRM_WINDOW_MS) {
            (context as? ComponentActivity)?.finish()
        } else {
            lastBackPressTime = currentTime
            Toast.makeText(context, exitToastMessage, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        drawingViewModel.loadSavedHistory(context)
        drawingViewModel.loadCachedImage(context)
        drawingViewModel.fetchLatestDrawing()
        drawingViewModel.refreshQuota()
    }

    LaunchedEffect(downloadedImage) {
        downloadedImage?.let { bytes ->
            LoveLetterWidget.updateWidgetImage(context, bytes)
        }
    }

    /** Opens the monetization sheet and returns false when the quota does not allow another send. */
    fun ensureCanSend(): Boolean {
        val currentQuota = quota
        if (currentQuota != null && !currentQuota.canSend) {
            monetization.openLimitReached()
            return false
        }
        return true
    }

    fun handleSendFailure(error: Throwable) {
        if (error is AppException.Api && error.errorCode == ApiErrorCode.QUOTA_EXCEEDED) {
            monetization.openLimitReached()
        } else {
            Toast.makeText(context, error.toUserFriendlyMessage(), Toast.LENGTH_LONG).show()
        }
    }

    fun sendDrawing() {
        if (isSending || !ensureCanSend()) return
        scope.launch {
            val imageBitmap = graphicsLayer.toImageBitmap()
            val pngByteArray = withContext(Dispatchers.Default) {
                imageBitmap.toPngByteArray()
            }
            drawingViewModel.uploadDrawing(pngByteArray)
                .onSuccess {
                    Toast.makeText(context, context.getString(R.string.toast_drawing_sent), Toast.LENGTH_SHORT).show()
                }
                .onFailure(::handleSendFailure)
        }
    }

    fun sendPhoto() {
        if (!ensureCanSend()) return
        val bytes = photoPicker.pendingBytes ?: return
        val isOnce = photoPicker.isViewOnce
        scope.launch {
            drawingViewModel.uploadPhoto(bytes, isViewOnce = isOnce)
                .onSuccess {
                    photoPicker.dismissPreview()
                    Toast.makeText(
                        context,
                        context.getString(if (isOnce) R.string.toast_view_once_photo_sent else R.string.toast_photo_sent),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .onFailure(::handleSendFailure)
        }
    }

    if (showDisconnectDialog) {
        DisconnectDialog(
            onConfirm = {
                showDisconnectDialog = false
                onDisconnectPair()
            },
            onDismiss = { showDisconnectDialog = false }
        )
    }

    if (showPartnerDrawingDialog) {
        PartnerArtDialog(
            imageBytes = downloadedImage,
            bitmap = partnerBitmap,
            onClose = { drawingViewModel.closePartnerArt() }
        )
    }

    if (showPartnerPhotoDialog) {
        PartnerPhotoDialog(
            imageBytes = partnerPhoto,
            bitmap = partnerPhotoBitmap,
            isViewOnce = isPartnerPhotoViewOnce,
            onClose = { drawingViewModel.closePartnerPhoto(context) }
        )
    }

    photoPicker.pendingBitmap?.let { previewBitmap ->
        PhotoPreviewDialog(
            bitmap = previewBitmap,
            isViewOnce = photoPicker.isViewOnce,
            isSending = isSendingPhoto,
            onViewOnceChange = { photoPicker.isViewOnce = it },
            onCancel = photoPicker::dismissPreview,
            onSend = ::sendPhoto
        )
    }

    MonetizationHost(
        controller = monetization,
        quota = quota,
        drawingViewModel = drawingViewModel
    )

    Scaffold(
        topBar = {
            DrawingTopBar(
                quota = quota,
                hasPartnerArt = partnerBitmap != null,
                hasPartnerPhoto = partnerPhotoBitmap != null,
                isPartnerPhotoViewOnce = isPartnerPhotoViewOnce,
                isFetching = isFetching,
                onQuotaClick = monetization::open,
                onOpenPartnerArt = { drawingViewModel.openPartnerArt() },
                onOpenPartnerPhoto = { drawingViewModel.openPartnerPhoto() },
                onDisconnect = { showDisconnectDialog = true }
            )
        },
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // DrawingCanvas has 100% of the remaining vertical space, no cards pushing or resizing it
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
                onSendAction = ::sendDrawing,
                onUndo = { drawingViewModel.onAction(DrawingAction.OnUndo) },
                onRedo = { drawingViewModel.onAction(DrawingAction.OnRedo) },
                canUndo = canUndo,
                canRedo = canRedo,
                onFill = { drawingViewModel.onAction(DrawingAction.OnFill(it)) },
                onSetBrushType = { drawingViewModel.onAction(DrawingAction.OnSetBrushType(it)) },
                onSetBrushLevel = { level ->
                    val size = when (level) { 1 -> 6f; 2 -> 20f; 3 -> 40f; else -> 80f }
                    drawingViewModel.onAction(DrawingAction.OnSetBrushSize(size))
                },
                brushThickness = state.brushThickness,
                currentBrushType = state.brushType,
                isSending = isSending,
                onPickPhoto = photoPicker::pick,
                isSendingPhoto = isSendingPhoto || photoPicker.isProcessing,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
