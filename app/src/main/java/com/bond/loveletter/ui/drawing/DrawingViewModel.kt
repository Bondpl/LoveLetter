package com.bond.loveletter.ui.drawing

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bond.loveletter.data.model.ColorSerializer
import com.bond.loveletter.data.model.OffsetSerializer
import com.bond.loveletter.data.model.QuotaStatusResponse
import com.bond.loveletter.data.repository.DrawingRepository
import com.bond.loveletter.data.repository.MonetizationRepository
import com.bond.loveletter.data.storage.CanvasStorage
import com.bond.loveletter.data.storage.SessionManager
import com.bond.loveletter.di.NetworkModule
import com.bond.loveletter.notification.DrawingUpdateBus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
enum class BrushType { DASHED, CONTINUOUS, MARKER, HIGHLIGHTER }

val flattenedColors = listOf(
    // Neutrals
    Color(0xFF000000), // black
    Color(0xFFB0B0B0), // grey
    Color(0xFFFFFFFF), // pure white (matches canvas)

    // Reds & Pinks
    Color(0xFFFF0000), // red
    Color(0xFFEB5050), // cherry red
    Color(0xFFF765B8), // pink
    Color(0xFFFF00FF), // magenta

    // Purples
    Color(0xFF5638B5), // purple

    // Blues
    Color(0xFF15268F), // navy blue
    Color(0xFF0000FF), // blue
    Color(0xFF2B98E0), // sky blue
    Color(0xFF84C0E8), // light opalite

    // Greens (grouped together)
    Color(0xFF1F660F), // forest green
    Color(0xFF00AA00), // green
    Color(0xFF4FAB61), // grass green

    // Yellows
    Color(0xFFFFFF00), // yellow
    Color(0xFFFAEA34), // banana yellow

    // Oranges & Browns
    Color(0xFFEB9E1E), // orange
    Color(0xFF5C3705)  // brown
)

@Serializable
data class PathData(
    val id: String,
    @Serializable(with = ColorSerializer::class)
    val color: Color,
    val path: List<@Serializable(with = OffsetSerializer::class) Offset>,
    val thickness: Float = 20f,
    val brushType: BrushType = BrushType.MARKER
)

@Serializable
data class DrawingState(
    @Serializable(with = ColorSerializer::class)
    val selectedColor: Color = Color(0xFF000000),
    val currentPath: PathData? = null,
    val paths: List<PathData> = emptyList(),
    @Serializable(with = ColorSerializer::class)
    val backgroundColor: Color = Color.White,
    val brushThickness: Float = 20f,
    val brushType: BrushType = BrushType.MARKER
)

sealed interface DrawingAction {
    data class OnSelectColor(val color: Color) : DrawingAction
    data class OnDrawingStart(val offset: Offset) : DrawingAction
    data class OnDraw(val offset: Offset) : DrawingAction
    data object OnDrawingEnd : DrawingAction
    data object OnUndo : DrawingAction
    data object OnRedo : DrawingAction
    data object OnClearCanvasClick : DrawingAction
    data class OnFill(val color: Color) : DrawingAction
    data class OnSetBrushSize(val size: Float) : DrawingAction
    data class OnSetBrushType(val brushType: BrushType) : DrawingAction
}

class DrawingViewModel(
    private val repository: DrawingRepository = NetworkModule.getDrawingRepository(),
    private val sessionManager: SessionManager = NetworkModule.getSessionManager(),
    private val monetizationRepository: MonetizationRepository = NetworkModule.getMonetizationRepository()
) : ViewModel() {

    val quota = monetizationRepository.quota
    val isLoadingQuota = monetizationRepository.isLoadingQuota

    private val _state = MutableStateFlow(DrawingState())
    val state = _state.asStateFlow()

    private val history = mutableListOf<DrawingState>()
    private val redoStack = mutableListOf<DrawingState>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo = _canRedo.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending = _isSending.asStateFlow()

    private val _isFetching = MutableStateFlow(false)
    val isFetching = _isFetching.asStateFlow()

    private val _downloadedImage = MutableStateFlow<ByteArray?>(null)
    val downloadedImage = _downloadedImage.asStateFlow()

    private val _partnerPhoto = MutableStateFlow<ByteArray?>(null)
    val partnerPhoto = _partnerPhoto.asStateFlow()

    private val _isPartnerPhotoViewOnce = MutableStateFlow(false)
    val isPartnerPhotoViewOnce = _isPartnerPhotoViewOnce.asStateFlow()

    private var currentPhotoIv: String? = null

    private val _showPartnerArt = MutableStateFlow(false)
    val showPartnerArt = _showPartnerArt.asStateFlow()

    private val _showPartnerPhoto = MutableStateFlow(false)
    val showPartnerPhoto = _showPartnerPhoto.asStateFlow()

    private val _isSendingPhoto = MutableStateFlow(false)
    val isSendingPhoto = _isSendingPhoto.asStateFlow()

    init {
        viewModelScope.launch {
            DrawingUpdateBus.drawingUpdates.collect { bytes ->
                _downloadedImage.value = bytes
            }
        }
        viewModelScope.launch {
            DrawingUpdateBus.photoUpdates.collect { update ->
                if (update.isViewOnce && !update.iv.isNullOrBlank() && sessionManager.isViewOnceConsumed(update.iv)) {
                    return@collect
                }
                _partnerPhoto.value = update.bytes
                _isPartnerPhotoViewOnce.value = update.isViewOnce
                currentPhotoIv = update.iv
                if (_showPartnerPhoto.value && update.isViewOnce && !update.iv.isNullOrBlank()) {
                    sessionManager.markViewOnceConsumed(update.iv)
                }
            }
        }
    }

    fun openPartnerArt() {
        _showPartnerArt.value = true
    }

    fun closePartnerArt() {
        _showPartnerArt.value = false
    }

    fun openPartnerPhoto() {
        _showPartnerPhoto.value = true
        if (_isPartnerPhotoViewOnce.value) {
            val iv = currentPhotoIv
            if (!iv.isNullOrBlank()) {
                sessionManager.markViewOnceConsumed(iv)
            }
        }
    }

    fun closePartnerPhoto(context: android.content.Context? = null) {
        _showPartnerPhoto.value = false
        if (_isPartnerPhotoViewOnce.value) {
            val iv = currentPhotoIv
            if (!iv.isNullOrBlank()) {
                sessionManager.markViewOnceConsumed(iv)
            }
            _partnerPhoto.value = null
            _isPartnerPhotoViewOnce.value = false
            currentPhotoIv = null
            if (context != null) {
                try {
                    java.io.File(context.filesDir, "latest_partner_photo.png").delete()
                    java.io.File(context.filesDir, "partner_photo_view_once.flag").delete()
                    java.io.File(context.filesDir, "partner_photo.iv").delete()
                } catch (_: Exception) {}
            }
        }
    }

    private fun isVisuallyEqual(a: DrawingState, b: DrawingState): Boolean {
        return a.backgroundColor == b.backgroundColor && a.paths == b.paths
    }

    fun onAction(action: DrawingAction) {
        when (action) {
            is DrawingAction.OnSelectColor -> {
                _state.update { it.copy(selectedColor = action.color) }
            }
            is DrawingAction.OnDrawingStart -> {
                saveToHistory()
                val newPath = PathData(
                    id = java.util.UUID.randomUUID().toString(),
                    color = _state.value.selectedColor,
                    path = listOf(action.offset),
                    thickness = _state.value.brushThickness,
                    brushType = _state.value.brushType
                )
                _state.update { it.copy(currentPath = newPath) }
            }
            is DrawingAction.OnDraw -> {
                _state.update { currentState ->
                    val updatedList = (currentState.currentPath?.path ?: emptyList()) + action.offset
                    currentState.copy(
                        currentPath = currentState.currentPath?.copy(path = updatedList)
                    )
                }
            }
            DrawingAction.OnDrawingEnd -> {
                _state.update { currentState ->
                    val current = currentState.currentPath
                    if (current != null) {
                        currentState.copy(
                            paths = currentState.paths + current,
                            currentPath = null
                        )
                    } else {
                        currentState
                    }
                }
                // The stroke is on the canvas only now, so undo availability changes here
                updateUndoRedo()
            }
            DrawingAction.OnUndo -> {
                while (history.isNotEmpty()) {
                    val previousState = history.removeAt(history.size - 1)
                    if (!isVisuallyEqual(previousState, _state.value)) {
                        if (redoStack.size >= MAX_HISTORY) {
                            redoStack.removeAt(0)
                        }
                        redoStack.add(_state.value.copy(currentPath = null))
                        _state.value = previousState.copy(
                            currentPath = null,
                            selectedColor = _state.value.selectedColor,
                            brushThickness = _state.value.brushThickness,
                            brushType = _state.value.brushType
                        )
                        break
                    }
                }
                updateUndoRedo()
            }
            DrawingAction.OnRedo -> {
                while (redoStack.isNotEmpty()) {
                    val nextState = redoStack.removeAt(redoStack.size - 1)
                    if (!isVisuallyEqual(nextState, _state.value)) {
                        if (history.size >= MAX_HISTORY) {
                            history.removeAt(0)
                        }
                        history.add(_state.value.copy(currentPath = null))
                        _state.value = nextState.copy(
                            currentPath = null,
                            selectedColor = _state.value.selectedColor,
                            brushThickness = _state.value.brushThickness,
                            brushType = _state.value.brushType
                        )
                        break
                    }
                }
                updateUndoRedo()
            }
            DrawingAction.OnClearCanvasClick -> {
                // If the canvas is already empty with default white background, do nothing!
                if (_state.value.paths.isEmpty() && _state.value.backgroundColor == Color.White) {
                    return
                }
                saveToHistory()
                _state.update {
                    it.copy(
                        paths = emptyList(),
                        currentPath = null,
                        backgroundColor = Color.White
                    )
                }
                updateUndoRedo()
            }
            is DrawingAction.OnFill -> {
                // If the canvas is already entirely this color with no paths, do nothing!
                if (_state.value.backgroundColor == action.color && _state.value.paths.isEmpty()) {
                    return
                }
                saveToHistory()
                _state.update {
                    it.copy(
                        backgroundColor = action.color,
                        paths = emptyList(),
                        currentPath = null
                    )
                }
                updateUndoRedo()
            }
            is DrawingAction.OnSetBrushSize -> {
                _state.update { it.copy(brushThickness = action.size) }
            }
            is DrawingAction.OnSetBrushType -> {
                _state.update { it.copy(brushType = action.brushType) }
            }
        }
    }

    private fun saveToHistory() {
        val stateToSave = _state.value.copy(currentPath = null)
        // If the state is visually identical to the last one in history, don't duplicate it
        if (history.isNotEmpty() && isVisuallyEqual(history.last(), stateToSave)) {
            return
        }
        redoStack.clear()
        if (history.size >= MAX_HISTORY) {
            history.removeAt(0)
        }
        history.add(stateToSave)
        updateUndoRedo()
    }

    private fun updateUndoRedo() {
        _canUndo.value = history.any { !isVisuallyEqual(it, _state.value) }
        _canRedo.value = redoStack.any { !isVisuallyEqual(it, _state.value) }
    }

    fun getHistoryToSave(): List<DrawingState> {
        return history + listOf(_state.value)
    }

    fun restoreHistory(savedHistory: List<DrawingState>) {
        if (savedHistory.isEmpty()) return
        history.clear()
        redoStack.clear()
        for (st in savedHistory) {
            if (history.isEmpty() || !isVisuallyEqual(history.last(), st)) {
                history.add(st.copy(currentPath = null))
            }
        }
        if (history.isNotEmpty()) {
            val last = history.removeAt(history.size - 1)
            _state.value = last
        }
        if (history.size > MAX_HISTORY) {
            val trimmed = history.takeLast(MAX_HISTORY)
            history.clear()
            history.addAll(trimmed)
        }
        updateUndoRedo()
    }

    fun loadSavedHistory(context: android.content.Context) {
        viewModelScope.launch {
            try {
                val savedHistory = CanvasStorage.loadHistory(context)
                if (savedHistory.isNotEmpty()) {
                    restoreHistory(savedHistory)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun clearAll(context: android.content.Context) {
        history.clear()
        redoStack.clear()
        updateUndoRedo()
        _state.value = DrawingState()
        _downloadedImage.value = null
        _partnerPhoto.value = null
        _isPartnerPhotoViewOnce.value = false
        _showPartnerArt.value = false
        _showPartnerPhoto.value = false
        monetizationRepository.clearQuota()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            CanvasStorage.clearHistory(context)
            try {
                java.io.File(context.filesDir, "latest_partner_photo.png").delete()
                java.io.File(context.filesDir, "partner_photo_view_once.flag").delete()
                java.io.File(context.filesDir, "partner_photo.iv").delete()
            } catch (_: Exception) {}
        }
    }

    private var quotaJob: Job? = null

    // Cold start asks for the quota from two places at nearly the same moment: a request
    // that is still running already returns the fresh value, so a second one is skipped.
    fun refreshQuota() {
        if (quotaJob?.isActive == true) return
        quotaJob = viewModelScope.launch {
            monetizationRepository.refreshQuota()
        }
    }

    suspend fun claimAdReward(): Result<QuotaStatusResponse> {
        return monetizationRepository.claimAdReward()
    }

    fun getUserId(): String? = sessionManager.getUserId()

    suspend fun uploadDrawing(pngByteArray: ByteArray): Result<Unit> {
        _isSending.value = true
        return try {
            val result = repository.sendDrawing(pngByteArray)
            delay(1000L)
            result
        } catch (e: Exception) {
            delay(1000L)
            Result.failure(e)
        } finally {
            _isSending.value = false
        }
    }

    suspend fun uploadPhoto(photoByteArray: ByteArray, isViewOnce: Boolean = false): Result<Unit> {
        _isSendingPhoto.value = true
        return try {
            val result = repository.sendPhoto(photoByteArray, isViewOnce = isViewOnce)
            delay(1000L)
            result
        } catch (e: Exception) {
            delay(1000L)
            Result.failure(e)
        } finally {
            _isSendingPhoto.value = false
        }
    }

    private var fetchJob: Job? = null

    // Same as refreshQuota: a fetch that is already running covers the repeated call
    // (screen start, onResume and the notification intent can all ask at once).
    fun fetchLatestDrawing() {
        if (fetchJob?.isActive == true) return
        fetchJob = viewModelScope.launch {
            _isFetching.value = true
            try {
                val result = repository.getLatestDrawing()
                result.onSuccess { payloadResult ->
                    if (payloadResult != null) {
                        val bytes = payloadResult.bytes
                        val iv = payloadResult.iv
                        if (com.bond.loveletter.util.DrawingPayloadUtils.isPhotoPayload(bytes)) {
                            val isOnce = com.bond.loveletter.util.DrawingPayloadUtils.isViewOncePhoto(bytes)
                            if (isOnce && sessionManager.isViewOnceConsumed(iv)) {
                                return@onSuccess
                            }
                            val photoBytes = com.bond.loveletter.util.DrawingPayloadUtils.extractPhotoBytes(bytes)
                            _partnerPhoto.value = photoBytes
                            _isPartnerPhotoViewOnce.value = isOnce
                            currentPhotoIv = iv
                            if (_showPartnerPhoto.value && isOnce && !iv.isNullOrBlank()) {
                                sessionManager.markViewOnceConsumed(iv)
                            }
                        } else {
                            _downloadedImage.value = bytes
                        }
                    }
                }
            } finally {
                _isFetching.value = false
            }
        }
    }

    fun loadCachedImage(context: android.content.Context) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                if (_downloadedImage.value == null) {
                    val file = java.io.File(context.filesDir, "latest_widget_image.png")
                    if (file.exists()) {
                        val bytes = file.readBytes()
                        if (bytes.isNotEmpty()) {
                            _downloadedImage.value = bytes
                        }
                    }
                }
                if (_partnerPhoto.value == null) {
                    val photoFile = java.io.File(context.filesDir, "latest_partner_photo.png")
                    val ivFile = java.io.File(context.filesDir, "partner_photo.iv")
                    val cachedIv = if (ivFile.exists()) ivFile.readText().trim() else null
                    val isViewOnce = java.io.File(context.filesDir, "partner_photo_view_once.flag").exists()
                    if (photoFile.exists()) {
                        if (isViewOnce && !cachedIv.isNullOrBlank() && sessionManager.isViewOnceConsumed(cachedIv)) {
                            photoFile.delete()
                            ivFile.delete()
                            java.io.File(context.filesDir, "partner_photo_view_once.flag").delete()
                        } else {
                            val bytes = photoFile.readBytes()
                            if (bytes.isNotEmpty()) {
                                _partnerPhoto.value = bytes
                                _isPartnerPhotoViewOnce.value = isViewOnce
                                currentPhotoIv = cachedIv
                                if (_showPartnerPhoto.value && isViewOnce && !cachedIv.isNullOrBlank()) {
                                    sessionManager.markViewOnceConsumed(cachedIv)
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    companion object {
        private const val MAX_HISTORY = 20
    }
}
