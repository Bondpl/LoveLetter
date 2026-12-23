package com.bond.loveletter.ui.partner

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bond.loveletter.R
import com.bond.loveletter.ui.common.DialogTitle
import com.bond.loveletter.ui.common.FittedImage
import com.bond.loveletter.ui.common.FullScreenDialog
import com.bond.loveletter.ui.common.ImageFrame
import com.bond.loveletter.util.saveImageToGallery
import com.bond.loveletter.util.savePhotoToGallery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Full-screen view of the drawing received from the partner. */
@Composable
fun PartnerArtDialog(
    imageBytes: ByteArray?,
    bitmap: ImageBitmap?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    PartnerImageDialog(
        title = stringResource(R.string.dialog_partner_art_title),
        subtitle = null,
        bitmap = bitmap,
        bitmapDescription = stringResource(R.string.cd_full_screen_partner_drawing),
        loadingText = stringResource(R.string.dialog_loading_drawing),
        frame = ImageFrame.Drawing,
        secure = false,
        saveContentDescription = stringResource(R.string.cd_download_to_phone),
        onSave = imageBytes?.let { bytes ->
            {
                scope.launch(Dispatchers.IO) {
                    val success = saveImageToGallery(context, bytes)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            context.getString(if (success) R.string.toast_drawing_saved_gallery else R.string.toast_drawing_save_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        },
        onClose = onClose
    )
}

/**
 * Full-screen view of the photo received from the partner.
 * A "view once" photo is protected from screenshots and cannot be saved.
 */
@Composable
fun PartnerPhotoDialog(
    imageBytes: ByteArray?,
    bitmap: ImageBitmap?,
    isViewOnce: Boolean,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    PartnerImageDialog(
        title = stringResource(R.string.dialog_partner_photo_title),
        subtitle = if (isViewOnce) stringResource(R.string.dialog_partner_photo_view_once_subtitle) else null,
        bitmap = bitmap,
        bitmapDescription = stringResource(R.string.cd_full_screen_partner_photo),
        loadingText = stringResource(R.string.dialog_loading_photo),
        frame = ImageFrame.Photo,
        secure = isViewOnce,
        saveContentDescription = stringResource(R.string.cd_download_photo_to_phone),
        onSave = if (isViewOnce) null else imageBytes?.let { bytes ->
            {
                scope.launch(Dispatchers.IO) {
                    val success = savePhotoToGallery(context, bytes)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            context.getString(if (success) R.string.toast_photo_saved_gallery else R.string.toast_photo_save_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        },
        onClose = onClose
    )
}

@Composable
private fun PartnerImageDialog(
    title: String,
    subtitle: String?,
    bitmap: ImageBitmap?,
    bitmapDescription: String,
    loadingText: String,
    frame: ImageFrame,
    secure: Boolean,
    saveContentDescription: String,
    onSave: (() -> Unit)?,
    onClose: () -> Unit
) {
    FullScreenDialog(onDismissRequest = onClose, secure = secure) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                DialogTitle(title)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onSave != null) {
                    IconButton(
                        onClick = onSave,
                        modifier = Modifier
                            .size(38.dp)
                            .background(Color.White.copy(alpha = 0.15f), CircleShape)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.outline_download_24),
                            contentDescription = saveContentDescription,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.btn_close), color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (bitmap != null) {
            FittedImage(bitmap = bitmap, contentDescription = bitmapDescription, frame = frame)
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
                        text = loadingText,
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 14.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(stringResource(R.string.dialog_btn_back_to_canvas))
        }
    }
}
