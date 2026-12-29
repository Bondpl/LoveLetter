package com.bond.loveletter.ui.legal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.bond.loveletter.R
import com.bond.loveletter.monetization.AdConsent

private const val PRIVACY_POLICY_URL = "https://bondpl.github.io/"

/** Privacy policy link, plus the ad consent options where the law requires them. */
@Composable
fun LegalLinks(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton(onClick = { runCatching { uriHandler.openUri(PRIVACY_POLICY_URL) } }) {
            Text(text = stringResource(R.string.legal_privacy_policy), fontSize = 12.sp)
        }
        val activity = context.findActivity()
        if (activity != null && AdConsent.isPrivacyOptionsRequired(context)) {
            TextButton(onClick = { AdConsent.showPrivacyOptions(activity) }) {
                Text(text = stringResource(R.string.legal_ad_privacy_options), fontSize = 12.sp)
            }
        }
    }
}

// Inside dialogs and bottom sheets the context only wraps the activity
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
