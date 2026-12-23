package com.bond.loveletter.ui.common

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Frame drawn around an image: a white "paper" for drawings, a subtle outline for photos. */
enum class ImageFrame { Drawing, Photo }

/** Decodes [bytes] off the main thread; returns null when the data is not a valid image. */
suspend fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = withContext(Dispatchers.Default) {
    try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (e: Exception) {
        null
    }
}

@Composable
fun rememberDecodedBitmap(bytes: ByteArray?): State<ImageBitmap?> =
    produceState<ImageBitmap?>(initialValue = null, bytes) {
        value = bytes?.let { decodeImageBitmap(it) }
    }

/** Shows [bitmap] letterboxed inside all the remaining height of the parent column. */
@Composable
fun ColumnScope.FittedImage(
    bitmap: ImageBitmap,
    contentDescription: String,
    frame: ImageFrame
) {
    val imageAspectRatio = remember(bitmap) {
        if (bitmap.height > 0) bitmap.width.toFloat() / bitmap.height.toFloat() else 1f
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        contentAlignment = Alignment.Center
    ) {
        val containerAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else 1f
        val sizeModifier = if (containerAspect > imageAspectRatio) {
            Modifier
                .fillMaxHeight()
                .width(maxHeight * imageAspectRatio)
        } else {
            Modifier
                .fillMaxWidth()
                .height(maxWidth / imageAspectRatio)
        }

        val framedModifier = when (frame) {
            ImageFrame.Drawing -> sizeModifier
                .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                .padding(1.5.dp)
                .clip(RoundedCornerShape(18.5.dp))
                .background(Color.White)

            ImageFrame.Photo -> sizeModifier
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
        }

        Box(modifier = framedModifier) {
            Image(
                bitmap = bitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
