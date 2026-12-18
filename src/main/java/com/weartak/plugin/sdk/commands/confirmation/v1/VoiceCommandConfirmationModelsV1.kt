package com.weartak.plugin.sdk.commands.confirmation.v1

import android.app.PendingIntent
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/** Host-attested policy, correlated to the unchanged command catalog snapshot. */
@Parcelize
data class VoiceCommandPolicyV1(
    val commandId: String,
    val catalogRevision: String,
    val code: Int,
    val riskFlags: Int = VoiceCommandConfirmationContractV1.RISK_UNCLASSIFIED,
) : Parcelable

/** Only OK carries commandId, launch capability and monotonic deadline; errors carry none. */
@Parcelize
data class VoiceCommandConfirmationLaunchV1(
    val requestId: String,
    val code: Int,
    val commandId: String? = null,
    val pendingIntent: PendingIntent? = null,
    val expiresAtElapsedRealtimeMillis: Long = 0,
) : Parcelable {
    override fun toString(): String = "VoiceCommandConfirmationLaunchV1(code=$code, capability=[redacted])"
}
