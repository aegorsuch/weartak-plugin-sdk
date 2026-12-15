package com.weartak.plugin.sdk.takgpt.v1

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Optional host-owned TAK GPT control negotiated via PluginInitParcel.hostExtras.
 * Both the exact version and Binder are required; missing or unknown versions are unsupported.
 *
 * State is a coarse host observation, not proof of bot identity, availability or model health.
 * The host owns discovery, selection, pins, routing and UI. It must scope observations to the
 * current transport and generation, reject ambiguous or unsafe routes, and recheck them before
 * side effects. No bot identifiers, chat contents or credentials cross this interface.
 *
 * The host must authorize the actual Binder caller and live enabled binding on every call, and
 * revoke access on stop, unbind or death. The plugin must discard the Binder when its binding
 * ends, handle Binder death and use worker threads. Poll only while UI is visible, at intervals
 * of at least [MIN_POLL_INTERVAL_MS]; there is no callback or background subscription.
 *
 * openChat is for explicit user actions only. ACCEPTED means the navigation request was accepted,
 * not that an activity became visible or a message was delivered. The host must respect Android
 * background activity launch restrictions and report failures; callers must not blindly retry
 * after an uncertain Binder result.
 */
object TakGptContractV1 {
    const val VERSION = 1
    const val EXTRA_VERSION = "com.weartak.plugin.takgpt.version"
    const val EXTRA_CONTROL = "com.weartak.plugin.takgpt.v1"
    const val MIN_POLL_INTERVAL_MS = 5_000L

    const val STATE_UNAVAILABLE = 0
    const val STATE_SEARCHING = 1
    const val STATE_AVAILABLE = 2
    const val STATE_SELECTION_REQUIRED = 3
    const val STATE_STALE = 4
    const val STATE_NO_BOT = 5
    const val STATE_ERROR = 6

    const val RESULT_ACCEPTED = 0
    const val RESULT_UNAVAILABLE = 1
    const val RESULT_UNAUTHORIZED = 2
    const val RESULT_INACTIVE = 3
    const val RESULT_BUSY = 4
    const val RESULT_SELECTION_REQUIRED = 5
    const val RESULT_FAILED = 6
}

@Parcelize
data class TakGptStateV1(val state: Int) : Parcelable
