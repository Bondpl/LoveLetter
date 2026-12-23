package com.bond.loveletter.monetization

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/** Ad consent (EEA, UK, Switzerland) through Google's User Messaging Platform. */
object AdConsent {
    private const val TAG = "AdConsent"

    private fun info(context: Context): ConsentInformation =
        UserMessagingPlatform.getConsentInformation(context)

    fun canRequestAds(context: Context): Boolean = info(context).canRequestAds()

    fun isPrivacyOptionsRequired(context: Context): Boolean =
        info(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    /**
     * Call on every app start. Shows the consent form when one is needed.
     * [onAdsAllowed] may be called twice, so it has to be safe to repeat.
     */
    fun gather(activity: Activity, onAdsAllowed: () -> Unit) {
        val consentInformation = info(activity)
        consentInformation.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    if (error != null) Log.w(TAG, "Consent form failed: ${error.message}")
                    if (consentInformation.canRequestAds()) onAdsAllowed()
                }
            },
            { error -> Log.w(TAG, "Consent info update failed: ${error.message}") }
        )
        // Consent given in an earlier session is usable without waiting for the update
        if (consentInformation.canRequestAds()) onAdsAllowed()
    }

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) Log.w(TAG, "Privacy options form failed: ${error.message}")
        }
    }
}
