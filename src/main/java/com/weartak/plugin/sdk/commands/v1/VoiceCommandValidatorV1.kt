package com.weartak.plugin.sdk.commands.v1

import android.os.Parcel
import android.os.Parcelable
import com.weartak.plugin.sdk.commands.v1.VoiceCommandContractV1 as C
import com.weartak.plugin.sdk.validation.ContractIssue
import com.weartak.plugin.sdk.validation.ContractValidationResult
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** Strict structural validation, without truncation/coercion. Does not authorize or dispatch. */
object VoiceCommandValidatorV1 {
    private val argumentName = Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}")
    private val token = Regex("[A-Za-z0-9._:/-]{1,${C.MAX_TOKEN_BYTES}}")
    private val catalogCodes = setOf(C.OK, C.UNSUPPORTED, C.UNAUTHORIZED, C.INACTIVE, C.STALE_CATALOG, C.BUSY, C.FAILED)

    fun validateCommand(command: VoiceCommandV1?): ContractValidationResult<VoiceCommandV1> {
        if (command == null) return error("command", "Command is null")
        if (!text(command.commandId, C.MAX_ID_BYTES) ||
            !text(command.sourceLabel, C.MAX_LABEL_BYTES) || !text(command.label, C.MAX_LABEL_BYTES)
        ) return error("command_text", "Command identifiers and labels must be bounded printable nonblank text")
        when (command.source) {
            C.SOURCE_BUILT_IN -> if (command.sourcePluginId != null) {
                return error("source", "Built-in commands cannot claim a plugin identity")
            }
            C.SOURCE_PLUGIN -> if (command.sourcePluginId == null || !text(command.sourcePluginId, C.MAX_ID_BYTES)) {
                return error("source", "Plugin commands require a bounded nonblank plugin identity")
            }
            else -> return error("source", "Unknown command source")
        }
        if (!validSpecs(command.arguments) || !validSpecs(command.outputs)) {
            return error("argument_specs", "Too many, duplicate or invalid input/output specifications")
        }
        return bounded(command)
    }

    fun validateCatalog(page: VoiceCommandCatalogV1?): ContractValidationResult<VoiceCommandCatalogV1> {
        if (page == null) return error("catalog", "Catalog page is null")
        if (page.code !in catalogCodes) return error("catalog_code", "Unknown or invalid catalog result code")
        if (page.code != C.OK) {
            return if (page.revision == null && page.commands.isEmpty() && page.nextCursor == null) bounded(page)
            else error("catalog_error", "Failed catalogs cannot carry partial commands or continuation state")
        }
        if (page.revision == null || !token.matches(page.revision) ||
            (page.nextCursor != null && !token.matches(page.nextCursor))
        ) return error("catalog_tokens", "Invalid revision or cursor")
        if (page.commands.size > C.MAX_COMMANDS_PER_PAGE ||
            page.commands.map { it.commandId }.toSet().size != page.commands.size ||
            (page.commands.isEmpty() && page.nextCursor != null)
        ) return error("catalog_commands", "Oversized, duplicate or empty intermediate page")
        for (command in page.commands) {
            val result = validateCommand(command)
            if (result is ContractValidationResult.Err) return result
        }
        return bounded(page)
    }

    fun validateRequest(request: VoiceCommandRequestV1?): ContractValidationResult<VoiceCommandRequestV1> {
        if (request == null) return error("request", "Request is null")
        if (!token.matches(request.requestId) || !token.matches(request.catalogRevision) ||
            !text(request.commandId, C.MAX_ID_BYTES)
        ) return error("request_ids", "Invalid request ID, revision or command ID")
        if (!validValues(request.arguments)) {
            return error("argument_value", "Too many, duplicate or invalid typed argument values")
        }
        return bounded(request)
    }

    /** Exact schema/revision match; absence of required args and extra args both fail closed. */
    fun validateInvocation(
        request: VoiceCommandRequestV1?,
        command: VoiceCommandV1?,
        catalogRevision: String,
    ): ContractValidationResult<VoiceCommandRequestV1> {
        val requestResult = validateRequest(request)
        if (requestResult is ContractValidationResult.Err) return requestResult
        val commandResult = validateCommand(command)
        if (commandResult is ContractValidationResult.Err) return commandResult
        requireNotNull(request)
        requireNotNull(command)
        if (request.catalogRevision != catalogRevision || request.commandId != command.commandId) {
            return error("stale_command", "Request does not match the current catalog revision and command")
        }
        if (!matchesSpecs(request.arguments, command.arguments)) {
            return error("argument_schema", "Missing required, unknown or mismatched argument")
        }
        if (!command.enabled) return error("disabled", "Command is disabled")
        if (command.confirmationRequired) return error("confirmation_required", "Host-owned user confirmation required")
        return ContractValidationResult.Ok(request)
    }

    fun validateResult(
        result: VoiceCommandResultV1?,
        request: VoiceCommandRequestV1,
        command: VoiceCommandV1? = null,
    ): ContractValidationResult<VoiceCommandResultV1> {
        if (result == null || result.code !in C.OK..C.OUTCOME_UNKNOWN) {
            return error("result_code", "Missing result or unknown result code")
        }
        if (result.requestId != request.requestId || result.commandId != request.commandId) {
            return error("result_ids", "Result does not match request")
        }
        if (result.message != null && !text(result.message, C.MAX_MESSAGE_BYTES)) {
            return error("result_message", "Result message must be bounded printable nonblank text")
        }
        if (!validValues(result.values) || result.provenance.size > C.MAX_PROVENANCE ||
            result.provenance.map { it.sourceId }.toSet().size != result.provenance.size ||
            result.provenance.any {
                !text(it.sourceId, C.MAX_ID_BYTES) || !text(it.label, C.MAX_LABEL_BYTES) ||
                    !text(it.revision, C.MAX_TOKEN_BYTES)
            }
        ) return error("result_values", "Invalid output values or provenance")
        if (result.code != C.OK && (result.values.isNotEmpty() || result.provenance.isNotEmpty())) {
            return error("result_values", "Only completed OK results may carry output values or provenance")
        }
        if (command != null) {
            val validation = validateCommand(command)
            if (validation is ContractValidationResult.Err) return validation
            if (command.commandId != request.commandId) return error("result_ids", "Command does not match request")
            if (result.code == C.OK && (!matchesSpecs(result.values, command.outputs) ||
                    (command.readOnly && result.provenance.isEmpty()))
            ) return error("result_schema", "Missing, unknown or mismatched output, or missing query provenance")
        }
        return bounded(result)
    }

    private fun knownType(type: Int) = type in C.TYPE_STRING..C.TYPE_DOUBLE

    private fun validSpecs(specs: List<VoiceCommandArgumentSpecV1>): Boolean =
        specs.size <= C.MAX_ARGUMENTS && specs.map { it.name }.toSet().size == specs.size &&
            specs.all { argumentName.matches(it.name) && text(it.label, C.MAX_LABEL_BYTES) && knownType(it.type) }

    private fun validValues(values: List<VoiceCommandArgumentV1>): Boolean =
        values.size <= C.MAX_ARGUMENTS && values.map { it.name }.toSet().size == values.size &&
            values.all { validArgument(it) }

    private fun matchesSpecs(
        values: List<VoiceCommandArgumentV1>,
        specs: List<VoiceCommandArgumentSpecV1>,
    ): Boolean {
        val byName = values.associateBy { it.name }
        val schema = specs.associateBy { it.name }
        return specs.none { it.required && it.name !in byName } && values.all { schema[it.name]?.type == it.type }
    }

    private fun validArgument(argument: VoiceCommandArgumentV1): Boolean {
        if (!argumentName.matches(argument.name) ||
            listOf(argument.stringValue, argument.booleanValue, argument.longValue, argument.doubleValue).count { it != null } != 1
        ) return false
        return when (argument.type) {
            C.TYPE_STRING -> argument.stringValue?.let { text(it, C.MAX_STRING_BYTES, allowEmpty = true) } == true
            C.TYPE_BOOLEAN -> argument.booleanValue != null
            C.TYPE_LONG -> argument.longValue != null
            C.TYPE_DOUBLE -> argument.doubleValue?.isFinite() == true
            else -> false
        }
    }

    private fun text(value: String, maxBytes: Int, allowEmpty: Boolean = false): Boolean {
        if ((!allowEmpty && value.isBlank()) || value.length > maxBytes || value.any { it.isISOControl() }) return false
        val encoder = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            encoder.encode(CharBuffer.wrap(value)).remaining() <= maxBytes
        } catch (_: CharacterCodingException) {
            false
        }
    }

    private fun <T : Parcelable> bounded(value: T): ContractValidationResult<T> {
        val parcel = Parcel.obtain()
        return try {
            value.writeToParcel(parcel, 0)
            if (parcel.dataSize() <= C.MAX_PARCEL_BYTES) ContractValidationResult.Ok(value)
            else error("payload_size", "Serialized payload exceeds ${C.MAX_PARCEL_BYTES} bytes")
        } finally {
            parcel.recycle()
        }
    }

    private fun error(code: String, message: String) = ContractValidationResult.Err(ContractIssue(code, message))
}
