package com.weartak.plugin.sdk.commands.v1

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/** IDs are opaque, globally unique and stable across restarts/localization, never list indices. */
@Parcelize
data class VoiceCommandV1(
    val commandId: String,
    val source: Int,
    val sourcePluginId: String?,
    val sourceLabel: String,
    val label: String,
    val arguments: List<VoiceCommandArgumentSpecV1> = emptyList(),
    val confirmationRequired: Boolean = false,
    val enabled: Boolean = true,
    val readOnly: Boolean = false,
    val outputs: List<VoiceCommandArgumentSpecV1> = emptyList(),
) : Parcelable

/** Unknown types are unsupported, never coerced to strings. No implicit defaults or null values. */
@Parcelize
data class VoiceCommandArgumentSpecV1(
    val name: String,
    val label: String,
    val type: Int,
    val required: Boolean,
) : Parcelable

/** Exactly one non-null value, matching type. Omit optional arguments rather than passing null. */
@Parcelize
data class VoiceCommandArgumentV1(
    val name: String,
    val type: Int,
    val stringValue: String? = null,
    val booleanValue: Boolean? = null,
    val longValue: Long? = null,
    val doubleValue: Double? = null,
) : Parcelable {
    override fun toString(): String = "VoiceCommandArgumentV1(name=$name, type=$type, value=[redacted])"
}

/** Non-OK pages have null revision/cursor and no commands; nextCursor=null marks the last page. */
@Parcelize
data class VoiceCommandCatalogV1(
    val code: Int,
    val revision: String? = null,
    val commands: List<VoiceCommandV1> = emptyList(),
    val nextCursor: String? = null,
) : Parcelable

@Parcelize
data class VoiceCommandRequestV1(
    val requestId: String,
    val catalogRevision: String,
    val commandId: String,
    val arguments: List<VoiceCommandArgumentV1> = emptyList(),
) : Parcelable {
    override fun toString(): String =
        "VoiceCommandRequestV1(requestId=$requestId, commandId=$commandId, arguments=[redacted])"
}

/** Echo request/command IDs. Message is optional user-facing detail, never a machine status. */
@Parcelize
data class VoiceCommandResultV1(
    val requestId: String,
    val commandId: String,
    val code: Int,
    val message: String? = null,
    val values: List<VoiceCommandArgumentV1> = emptyList(),
    val provenance: List<VoiceCommandProvenanceV1> = emptyList(),
) : Parcelable {
    override fun toString(): String = "VoiceCommandResultV1(code=$code, details=[redacted])"
}

/** Local evidence reference, not evidence content or a claim that the SDK verified it. */
@Parcelize
data class VoiceCommandProvenanceV1(
    val sourceId: String,
    val label: String,
    val revision: String,
) : Parcelable
