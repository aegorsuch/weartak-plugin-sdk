package com.weartak.plugin.sdk.commands.v1

import android.os.Bundle

/**
 * Optional, independently versioned hostExtras extension; no base API version bump is needed.
 * Both exact [VERSION] and [EXTRA_CONTROL] Binder must be present. Old hosts are unsupported,
 * not an empty catalog. Discard Binder, snapshots and cursors on stop/unbind/death; use worker
 * threads and treat RemoteException as an uncertain outcome, never as success or a retry signal.
 *
 * Host MUST authorize Binder.getCallingUid against the live enabled caller binding on every
 * call, scope cursors/revisions/request IDs to that binding, and revoke them on teardown.
 * Discovery is an allowlist of user-facing actions, not reflection over all host/plugin methods.
 * Recheck target identity, enabled state, argument schema, revision and authorization atomically
 * before dispatch. Do not trust caller-supplied source metadata or parse command IDs as routes.
 *
 * Only explicit user intent may invoke. Confirmation-required commands return
 * [CONFIRMATION_REQUIRED] without dispatch. Host owns confirmation initiation: it may retain
 * the immutable validated request and present host UI/notification on the legacy path, executing only after the
 * wearer approves there and all policy/revision checks pass again. If safe UI is unavailable,
 * do not dispatch. No caller assertion, token or argument can bypass confirmation. Caller may
 * report awaiting host confirmation; there is no completion callback or resume method.
 * Never expose credentials,
 * arbitrary intents, shell commands or privileged/internal actions through this catalog.
 * readOnly marks query tools: host must guarantee no command side effects and ground returned
 * values in verified local data, including provenance identifying that data and its revision.
 * Source references are untrusted metadata until the host verifies them; the SDK validates shape
 * only. Neither OK nor a query value implies a domain safety judgment. Legacy void plugin actions
 * cannot supply query results: return ACCEPTED without values, never fabricate an answer.
 *
 * Snapshots have one opaque revision across all pages, unique command IDs and no partial error
 * pages. Cursors are opaque and binding/snapshot-scoped. Changes to commands, argument schemas,
 * confirmation policy or enabled state invalidate revisions/cursors with [STALE_CATALOG].
 * Empty successful catalog is valid. Clients must not invoke until every page is collected and
 * validated; discard the entire snapshot on error, duplicate IDs, revision change or cursor loop.
 *
 * Each request ID identifies exactly one immutable request for the binding lifetime. Host must
 * retain dispatch records for that lifetime, return the recorded result for identical retries,
 * reject reuse with different content as [INVALID_REQUEST], and reject new requests with [BUSY]
 * before dispatch if retention is exhausted. An uncertain dispatch must remain [OUTCOME_UNKNOWN],
 * never dispatch again. Callers must not automatically retry with a new request ID.
 * Replaying a confirmation request must not open another prompt or execute again; its original
 * CONFIRMATION_REQUIRED result remains the plugin's observation, even after host UI completion.
 *
 * Optional commands.confirmation.v1 adds explicit per-binding opt-in to contextual host UI
 * without notifications, confirming only host-classified alerts/deletions. It does not change
 * this wire contract or behavior for legacy sessions; see docs/local-voice-command-v1.md.
 */
object VoiceCommandContractV1 {
    const val VERSION = 1
    const val EXTRA_VERSION = "com.weartak.plugin.commands.version"
    const val EXTRA_CONTROL = "com.weartak.plugin.commands.v1"

    const val SOURCE_BUILT_IN = 1
    const val SOURCE_PLUGIN = 2
    const val TYPE_STRING = 1
    const val TYPE_BOOLEAN = 2
    const val TYPE_LONG = 3
    const val TYPE_DOUBLE = 4

    /** Completed local action only; not downstream transport delivery. */
    const val OK = 0
    /** Dispatch accepted, e.g. legacy void invokeMainUiAction; completion is not known. */
    const val ACCEPTED = 1
    const val UNSUPPORTED = 2
    const val UNAUTHORIZED = 3
    const val INACTIVE = 4
    const val INVALID_REQUEST = 5
    const val NOT_FOUND = 6
    const val DISABLED = 7
    const val STALE_CATALOG = 8
    const val CONFIRMATION_REQUIRED = 9
    const val BUSY = 10
    /** Failure known to have occurred before any side effect. */
    const val FAILED = 11
    /** Side effects may have occurred; do not retry automatically. */
    const val OUTCOME_UNKNOWN = 12

    const val MAX_COMMANDS_PER_PAGE = 32
    const val MAX_ARGUMENTS = 16
    const val MAX_PROVENANCE = 8
    const val MAX_ID_BYTES = 256
    const val MAX_TOKEN_BYTES = 128
    const val MAX_LABEL_BYTES = 256
    const val MAX_STRING_BYTES = 1024
    const val MAX_MESSAGE_BYTES = 512
    /** Each request, catalog page and result must fit separately, before Binder framing. */
    const val MAX_PARCEL_BYTES = 64 * 1024

    @Suppress("DEPRECATION")
    fun fromHostExtras(extras: Bundle): IVoiceCommandHostV1? {
        if (extras.get(EXTRA_VERSION) != VERSION) return null
        val binder = extras.get(EXTRA_CONTROL) as? android.os.IBinder ?: return null
        return IVoiceCommandHostV1.Stub.asInterface(binder)
    }
}
