package com.weartak.plugin.sdk.logshare.v1

import android.os.Bundle

/**
 * Optional host-owned log sharing, discovered using both exact version and Binder in
 * PluginInitParcel.hostExtras. No existing AIDL transaction or parcel layout changes.
 *
 * Caller may stage ONLY after a foreground wearer action. No recipient, host path, filename,
 * package metadata, caller Intent or silent send crosses this interface. The payload is
 * 1..[MAX_LOG_BYTES] bytes of strict UTF-8 text via a read-only regular-file descriptor.
 * The host must authenticate the actual Binder UID and live enabled plugin binding on every
 * call; Binder possession and caller-supplied requestId are not authorization.
 *
 * stage synchronously duplicates the descriptor and reserves a binding-scoped request record;
 * it must not read payload or perform network/UI work on the Binder thread. ACCEPTED means
 * background staging queued, not consent, transfer, acceptance by recipient or delivery.
 * Reused IDs return REPLAYED_REQUEST and never start another copy or send, even after failure;
 * the client may query the original result. Retain records for the binding lifetime, reject
 * new work before copying if record capacity is exhausted, and never retry automatically
 * after an uncertain Binder outcome.
 *
 * The host validates descriptor type/access and exact declared length, EOF, strict UTF-8,
 * bounded cancellable read/time and current binding while copying to a private snapshot.
 * Do not trust metadata, file extension or caller-owned file mutability. Size limits must be
 * enforced on actual bytes as well as declarations. Host closes duplicated descriptors on
 * every path, wipes/deletes staged data when no longer needed, and caps staged lifetime and
 * concurrent work. No log content or contact identity belongs in results or diagnostic logs.
 *
 * READY means a validated private snapshot exists, not that any disclosure occurred.
 * A foreground caller may obtain the host-created immutable one-shot private Activity
 * PendingIntent and launch its IntentSender without fill-in Intent or flag overrides after
 * an explicit wearer action. This must not send automatically or rely on background launches.
 * The host alone presents a privacy warning (including plaintext local Wi-Fi), destination and
 * fresh non-self contact selection, and explicit consent; it packages the reviewed snapshot.
 * It must recheck caller session, selected transport/contact, snapshot and consent before
 * upload/send, and revalidate as required by the core transport. Use existing authenticated
 * server/local workflow and bound the generated mission package, including overhead, to 8 MiB.
 *
 * getReview first issues a single binding/request-scoped capability only for READY. Repeated
 * lookups return the same unconsumed PendingIntent and expiry, never extend/remint it; its intent must
 * use unique request identity, no caller-supplied data and no new-task fallback. Revoke on
 * teardown, expiry, cancellation and consumption. PendingIntent is a bearer capability, not
 * proof of launching UID. The host checks live binding, expiry and pending state when its
 * private Activity opens and again at consent, and atomically consumes consent before sending.
 * The client verifies creator UID/package, immutable flag, Activity type and expiry; one-shot
 * creation and host-side enforcement cannot be verified through these client-side checks.
 *
 * Poll status on a worker only while UI is visible, no more often than [MIN_POLL_INTERVAL_MS].
 * Before transfer starts cancel OK guarantees no transfer; once sending starts return TOO_LATE,
 * and never report cancellation as proof of non-delivery. RECEIVED and REJECTED require an
 * actual recipient acknowledgement; no acknowledgement by 120 seconds is UNCONFIRMED.
 * Failure or disconnect after upload began may still mean disclosure; never claim otherwise.
 * Release resources on teardown, but do not claim a previously started transfer was undone.
 * The SDK provides wire shapes and structural checks only; it implements no host guarantees.
 */
object LogShareContractV1 {
    const val VERSION = 1
    const val EXTRA_VERSION = "com.weartak.plugin.logshare.version"
    const val EXTRA_CONTROL = "com.weartak.plugin.logshare.v1"
    const val MAX_LOG_BYTES = 1_048_576L
    const val MAX_STAGE_LIFETIME_MS = 300_000L
    const val MIN_POLL_INTERVAL_MS = 5_000L
    const val MAX_REQUEST_ID_LENGTH = 128
    const val MIN_REVIEW_API = 31

    const val OK = 0
    const val ACCEPTED = OK
    const val UNSUPPORTED = 1
    const val INVALID_REQUEST = 2
    const val TOO_LARGE = 3
    const val REPLAYED_REQUEST = 4
    const val UNAUTHORIZED = 5
    const val INACTIVE = 6
    const val BUSY = 7
    const val UNAVAILABLE = 8
    const val FAILED = 9
    const val NOT_FOUND = 10
    const val NOT_READY = 11
    const val EXPIRED = 12
    const val TOO_LATE = 13

    const val STATE_NONE = 0
    const val STAGING = 1
    const val READY = 2
    const val REVIEWING = 3
    const val SENDING = 4
    const val RECEIVED = 5
    const val REJECTED = 6
    const val UNCONFIRMED = 7
    const val TRANSFER_FAILED = 8
    const val CANCELLED = 9
    const val STAGE_EXPIRED = 10

    @Suppress("DEPRECATION")
    fun fromHostExtras(extras: Bundle): IPluginLogShareHostV1? {
        if (extras.get(EXTRA_VERSION) != VERSION) return null
        val binder = extras.get(EXTRA_CONTROL) as? android.os.IBinder ?: return null
        return IPluginLogShareHostV1.Stub.asInterface(binder)
    }
}
