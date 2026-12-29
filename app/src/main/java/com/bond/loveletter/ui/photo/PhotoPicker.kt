package com.bond.loveletter.ui.photo

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.bond.loveletter.R
import com.bond.loveletter.ui.common.decodeImageBitmap
import com.bond.loveletter.util.ImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * State of the "send a photo" flow: picking from the gallery, compressing and previewing
 * before the photo is sent. The preview is visible while [pendingBitmap] is not null.
 */
@Stable
class PhotoPickerState {
    var pendingBytes by mutableStateOf<ByteArray?>(null)
        private set
    var pendingBitmap by mutableStateOf<ImageBitmap?>(null)
        private set
    var isViewOnce by mutableStateOf(false)
    var isProcessing by mutableStateOf(false)
        private set

    internal lateinit var launcher: ManagedActivityResultLauncher<String, Uri?>

    fun pick() {
        launcher.launch("image/*")
    }

    fun dismissPreview() {
        pendingBitmap = null
        pendingBytes = null
    }

    internal suspend fun process(context: Context, uri: Uri) {
        isProcessing = true
        try {
            val compressedBytes = withContext(Dispatchers.IO) {
                ImageCompressor.processAndCompressImage(context, uri)
            }
            val bitmap = decodeImageBitmap(compressedBytes)
            if (bitmap != null) {
                pendingBytes = compressedBytes
                pendingBitmap = bitmap
                isViewOnce = false
            } else {
                Toast.makeText(context, context.getString(R.string.toast_failed_decode_photo), Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, context.getString(R.string.toast_failed_process_photo), Toast.LENGTH_LONG).show()
        } finally {
            isProcessing = false
        }
    }
}

@Composable
fun rememberPhotoPicker(): PhotoPickerState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { PhotoPickerState() }

    state.launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch { state.process(context.applicationContext, uri) }
        }
    }
    return state
}
