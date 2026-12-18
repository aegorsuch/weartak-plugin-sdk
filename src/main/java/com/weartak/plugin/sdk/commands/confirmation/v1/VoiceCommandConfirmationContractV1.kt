package com.weartak.plugin.sdk.commands.confirmation.v1

import android.os.Bundle
import com.weartak.plugin.sdk.commands.v1.VoiceCommandContractV1

/**
 * Optional extension alongside commands.v1; all existing Binder/parcel layouts stay frozen.
 * The negotiated path confirms only host-classified alerts/deletions, in a task-local host
 * dialog Activity over foreground TAK GPT. Routine actions do not prompt. Unknown risk is
 * unavailable, never inferred from labels or treated as routine. Only host-trusted policy
 * bound to the exact target identity, action and argument semantics can classify plugin risk.
 *
 * Client MUST call enableInContext successfully BEFORE fetching a fresh catalog or invoking.
 * First opt-in is permitted only before pending commands, on API 31+; reject with BUSY if
 * legacy pending work exists. Repeated successful opt-in is idempotent and resets nothing.
 * On success host invalidates old snapshots and enables no-notification staging for that
 * binding only. Without opt-in, legacy v1 sessions remain unchanged. Failed opt-in must not
 * fall through to notification-backed invocation. getPolicy/getLaunch require opt-in; mode
 * is revoked on teardown and cannot be restored by replaying an old capability.
 *
 * getLaunch only retrieves a capability for an immutable, validated request already staged
 * by commands.v1 invoke with CONFIRMATION_REQUIRED. Authenticate the actual Binder UID/live
 * binding on policy lookup and issuance; scope request lookup to that binding. No target,
 * details, approval Boolean or caller-created Intent is accepted by getLaunch.
 *
 * Host creates an explicit private Activity PendingIntent with FLAG_IMMUTABLE|FLAG_ONE_SHOT,
 * unique Intent identity per binding/request (extras alone are NOT identity), no NEW_TASK,
 * NEW_DOCUMENT or MULTIPLE_TASK. Never reuse/update a capability for different content.
 * Repeated lookups return the same unconsumed capability/expiry, never remint or extend it.
 * Cancel/revoke on teardown, expiry, rejection or consumption, including pending UI on close.
 * Successful Binder return does not revoke a still-valid capability.
 *
 * Only a foreground caller Activity may launch its IntentSender, with null fill-in Intent and
 * no flag overrides. No notification, notification permission, background fallback, automatic
 * launch or separate task is permitted on this path. If safe contextual UI is unavailable,
 * refuse without dispatch. API 31+ is required for client verification of Activity/immutability.
 *
 * PendingIntent is a bearer capability, NOT proof of launching UID. Client verifies creator
 * package/UID against its authenticated host. Host checks stored binding, target, request,
 * revision, risk, arguments and elapsedRealtime expiry both at UI entry and approval. The
 * private host UI displays host-retained details; explicit wearer approval there is the ONLY
 * authorization to dispatch. Opening the UI or an Activity result is not approval/completion.
 * Consume the pending record atomically before dispatch and preserve at-most-once semantics.
 * Android one-shot delivery alone does not implement these server-side guarantees.
 *
 * No completion callback/resume/approval API. Original CONFIRMATION_REQUIRED remains caller's
 * observation. Missing extension preserves legacy behavior; never invent a fallback approval.
 */
object VoiceCommandConfirmationContractV1 {
    const val VERSION = 1
    const val EXTRA_VERSION = "com.weartak.plugin.commands.confirmation.version"
    const val EXTRA_CONTROL = "com.weartak.plugin.commands.confirmation.v1"
    const val MIN_LAUNCH_API = 31
    const val MAX_LIFETIME_MS = 60_000L

    const val RISK_UNCLASSIFIED = -1
    const val RISK_ROUTINE = 0
    const val RISK_ALERT = 1
    const val RISK_DELETION = 2
    const val RISK_ALL = RISK_ALERT or RISK_DELETION

    const val OK = VoiceCommandContractV1.OK
    const val UNSUPPORTED = VoiceCommandContractV1.UNSUPPORTED
    const val UNAUTHORIZED = VoiceCommandContractV1.UNAUTHORIZED
    const val INACTIVE = VoiceCommandContractV1.INACTIVE
    const val INVALID_REQUEST = VoiceCommandContractV1.INVALID_REQUEST
    const val NOT_FOUND = VoiceCommandContractV1.NOT_FOUND
    const val STALE_CATALOG = VoiceCommandContractV1.STALE_CATALOG
    const val BUSY = VoiceCommandContractV1.BUSY
    const val FAILED = VoiceCommandContractV1.FAILED
    const val EXPIRED = 13
    const val CONSUMED = 14
    const val UNCLASSIFIED = 15

    /** Reject unknown risk rather than quietly removing or adding confirmation. */
    fun requiresConfirmation(riskFlags: Int): Boolean {
        require(riskFlags in RISK_ROUTINE..RISK_ALL) { "Unclassified or unsupported action risk" }
        return riskFlags != RISK_ROUTINE
    }

    @Suppress("DEPRECATION")
    fun fromHostExtras(extras: Bundle): IVoiceCommandConfirmationHostV1? {
        if (VoiceCommandContractV1.fromHostExtras(extras) == null || extras.get(EXTRA_VERSION) != VERSION) return null
        val binder = extras.get(EXTRA_CONTROL) as? android.os.IBinder ?: return null
        return IVoiceCommandConfirmationHostV1.Stub.asInterface(binder)
    }
}
