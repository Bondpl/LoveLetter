package com.bond.loveletter.ui.photo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bond.loveletter.R
import com.bond.loveletter.ui.common.DialogTitle
import com.bond.loveletter.ui.common.FittedImage
import com.bond.loveletter.ui.common.FullScreenDialog
import com.bond.loveletter.ui.common.ImageFrame

/** Preview of the picked photo with the "view once" option, shown before sending. */
@Composable
fun PhotoPreviewDialog(
    bitmap: ImageBitmap,
    isViewOnce: Boolean,
    isSending: Boolean,
    onViewOnceChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    FullScreenDialog(onDismissRequest = { if (!isSending) onCancel() }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DialogTitle(stringResource(R.string.dialog_photo_preview_title))
            TextButton(
                onClick = { if (!isSending) onCancel() },
                enabled = !isSending
            ) {
                Text(stringResource(R.string.btn_cancel), color = Color.White, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        FittedImage(
            bitmap = bitmap,
            contentDescription = stringResource(R.string.cd_photo_preview),
            frame = ImageFrame.Photo
        )

        Spacer(modifier = Modifier.height(16.dp))

        ViewOnceToggle(
            isViewOnce = isViewOnce,
            enabled = !isSending,
            onChange = onViewOnceChange
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !isSending,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) {
                Text(stringResource(R.string.btn_cancel))
            }

            Button(
                onClick = onSend,
                enabled = !isSending,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                if (isSending) {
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

@Composable
private fun ViewOnceToggle(
    isViewOnce: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isViewOnce)
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else
                    Color.White.copy(alpha = 0.08f)
            )
            .border(
                width = 1.dp,
                color = if (isViewOnce)
                    MaterialTheme.colorScheme.primary
                else
                    Color.White.copy(alpha = 0.15f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(enabled = enabled) { onChange(!isViewOnce) }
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
                        if (isViewOnce)
                            MaterialTheme.colorScheme.primary
                        else
                            Color.White.copy(alpha = 0.2f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "①",
                    color = if (isViewOnce) MaterialTheme.colorScheme.onPrimary else Color.White,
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
                    text = if (isViewOnce)
                        stringResource(R.string.dialog_photo_preview_view_once_desc_on)
                    else
                        stringResource(R.string.dialog_photo_preview_view_once_desc_off),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
            }
        }
        Switch(
            checked = isViewOnce,
            onCheckedChange = onChange,
            enabled = enabled
        )
    }
}
