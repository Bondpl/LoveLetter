package com.bond.loveletter.ui.drawing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bond.loveletter.R
import com.bond.loveletter.data.model.QuotaStatusResponse

@Composable
fun DrawingTopBar(
    quota: QuotaStatusResponse?,
    hasPartnerArt: Boolean,
    hasPartnerPhoto: Boolean,
    isPartnerPhotoViewOnce: Boolean,
    isFetching: Boolean,
    onQuotaClick: () -> Unit,
    onOpenPartnerArt: () -> Unit,
    onOpenPartnerPhoto: () -> Unit,
    onDisconnect: () -> Unit
) {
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
            if (quota != null) {
                QuotaPill(quota = quota, onClick = onQuotaClick)
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasPartnerArt) {
                    TopBarTonalButton(
                        text = stringResource(R.string.topbar_partners_art),
                        onClick = onOpenPartnerArt
                    )
                }

                if (hasPartnerPhoto) {
                    TopBarTonalButton(
                        text = if (isPartnerPhotoViewOnce) stringResource(R.string.topbar_partners_photo_view_once) else stringResource(R.string.topbar_partners_photo),
                        textColor = if (isPartnerPhotoViewOnce) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        onClick = onOpenPartnerPhoto
                    )
                }
            }

            if (isFetching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
            }

            TextButton(
                onClick = onDisconnect,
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
}

@Composable
private fun QuotaPill(
    quota: QuotaStatusResponse,
    onClick: () -> Unit
) {
    val isPro = quota.isPro
    val totalLeft = quota.freeRemaining + quota.adCredits
    val containerColor = when {
        isPro -> MaterialTheme.colorScheme.primaryContainer
        totalLeft > 0 -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when {
        isPro -> MaterialTheme.colorScheme.onPrimaryContainer
        totalLeft > 0 -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onErrorContainer
    }
    val text = when {
        isPro -> stringResource(R.string.pro_badge_short)
        totalLeft > 0 -> stringResource(R.string.quota_pill_remaining, totalLeft)
        else -> stringResource(R.string.quota_pill_empty)
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun TopBarTonalButton(
    text: String,
    onClick: () -> Unit,
    textColor: Color = Color.Unspecified
) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = Modifier.height(32.dp),
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            color = textColor
        )
    }
}
