package com.weartak.plugin.sdk.commands.v1

import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import com.weartak.plugin.sdk.commands.v1.VoiceCommandContractV1 as C
import com.weartak.plugin.sdk.model.PluginInitParcel
import com.weartak.plugin.sdk.validation.ContractValidationResult
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceCommandContractV1Test {
    private val command = VoiceCommandV1(
        commandId = "plugin:weather:forecast",
        source = C.SOURCE_PLUGIN,
        sourcePluginId = "weather",
        sourceLabel = "Weather",
        label = "Local forecast",
        arguments = listOf(
            VoiceCommandArgumentSpecV1("place", "Place", C.TYPE_STRING, true),
            VoiceCommandArgumentSpecV1("extended", "Extended", C.TYPE_BOOLEAN, false),
            VoiceCommandArgumentSpecV1("days", "Days", C.TYPE_LONG, false),
            VoiceCommandArgumentSpecV1("latitude", "Latitude", C.TYPE_DOUBLE, false),
        ),
        readOnly = true,
        outputs = listOf(VoiceCommandArgumentSpecV1("forecast", "Forecast", C.TYPE_STRING, true)),
    )
    private val request = VoiceCommandRequestV1(
        "request-1", "revision-1", command.commandId,
        listOf(
            VoiceCommandArgumentV1("place", C.TYPE_STRING, stringValue = "Austin"),
            VoiceCommandArgumentV1("extended", C.TYPE_BOOLEAN, booleanValue = false),
            VoiceCommandArgumentV1("days", C.TYPE_LONG, longValue = Long.MAX_VALUE),
            VoiceCommandArgumentV1("latitude", C.TYPE_DOUBLE, doubleValue = 30.2672),
        ),
    )
    private val page = VoiceCommandCatalogV1(C.OK, "revision-1", listOf(command), "page-2")
    private val result = VoiceCommandResultV1(
        request.requestId, request.commandId, C.OK, "Local forecast ready",
        listOf(VoiceCommandArgumentV1("forecast", C.TYPE_STRING, stringValue = "Clear")),
        listOf(VoiceCommandProvenanceV1("local:forecast", "Local forecast dataset", "2026-12-18")),
    )

    @Test
    fun initNegotiatesOnlyExactVersionAndBinderWithoutChangingLegacyShape() {
        val host = RecordingHost()
        val empty = roundTrip(PluginInitParcel("host", 123, "plugin"))
        assertNull(C.fromHostExtras(empty.hostExtras))
        val extras = Bundle().apply {
            putInt(C.EXTRA_VERSION, C.VERSION)
            putBinder(C.EXTRA_CONTROL, host)
        }
        val init = roundTrip(PluginInitParcel("host", 123, "plugin", extras))
        assertSame(host, C.fromHostExtras(init.hostExtras))
        extras.putInt(C.EXTRA_VERSION, 2)
        assertNull(C.fromHostExtras(extras))
        extras.putString(C.EXTRA_VERSION, "1")
        assertNull(C.fromHostExtras(extras))
        extras.putInt(C.EXTRA_VERSION, 1)
        extras.remove(C.EXTRA_CONTROL)
        assertNull(C.fromHostExtras(extras))
        extras.putString(C.EXTRA_CONTROL, "not-a-binder")
        assertNull(C.fromHostExtras(extras))
        extras.remove(C.EXTRA_VERSION)
        extras.putBinder(C.EXTRA_CONTROL, host)
        assertNull(C.fromHostExtras(extras))
    }

    @Test
    fun parcelRoundTripsPreserveSourcesSchemasTypedInputsOutputsAndProvenance() {
        assertEquals(page, roundTrip(page))
        assertEquals(request, roundTrip(request))
        assertEquals(result, roundTrip(result))
        assertEquals(
            command.copy(source = C.SOURCE_BUILT_IN, sourcePluginId = null, confirmationRequired = true),
            roundTrip(command.copy(source = C.SOURCE_BUILT_IN, sourcePluginId = null, confirmationRequired = true)),
        )
    }

    @Test
    fun generatedBinderProxyCarriesNullableCursorAndExplicitDispatchResults() {
        val host = RecordingHost()
        val proxy = IVoiceCommandHostV1.Stub.asInterface(object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
                host.transact(code, data, reply, flags)
        })
        assertNotSame(host, proxy)
        assertEquals(page, proxy.getCatalog(null))
        assertNull(host.lastCursor)
        assertEquals(page.copy(nextCursor = null), proxy.getCatalog("page-2"))
        assertEquals("page-2", host.lastCursor)
        assertEquals(result, proxy.invoke(request))
        assertEquals(request, host.lastRequest)
    }

    @Test
    fun validInvocationAllowsAllPrimitiveTypesWithoutCoercion() {
        ok(VoiceCommandValidatorV1.validateCatalog(page))
        ok(VoiceCommandValidatorV1.validateInvocation(request, command, "revision-1"))
        ok(VoiceCommandValidatorV1.validateResult(result, request, command))
        ok(VoiceCommandValidatorV1.validateInvocation(request.copy(arguments = request.arguments.take(1)), command, "revision-1"))
        ok(VoiceCommandValidatorV1.validateRequest(request.copy(arguments = listOf(
            VoiceCommandArgumentV1("empty", C.TYPE_STRING, stringValue = ""),
            VoiceCommandArgumentV1("zero", C.TYPE_LONG, longValue = 0),
        ))))
    }

    @Test
    fun rejectsMissingExtraDuplicateAndWrongTypeArguments() {
        val invalid = listOf(
            emptyList(),
            request.arguments + request.arguments.first(),
            request.arguments + VoiceCommandArgumentV1("unexpected", C.TYPE_BOOLEAN, booleanValue = true),
            listOf(VoiceCommandArgumentV1("place", C.TYPE_LONG, longValue = 2)),
        )
        for (arguments in invalid) {
            err(VoiceCommandValidatorV1.validateInvocation(request.copy(arguments = arguments), command, "revision-1"))
        }
    }

    @Test
    fun rejectsAmbiguousMissingUnknownAndNonfiniteValues() {
        val invalid = listOf(
            VoiceCommandArgumentV1("value", C.TYPE_STRING),
            VoiceCommandArgumentV1("value", C.TYPE_STRING, stringValue = "x", booleanValue = true),
            VoiceCommandArgumentV1("value", C.TYPE_STRING, longValue = 1),
            VoiceCommandArgumentV1("value", 999, stringValue = "x"),
            VoiceCommandArgumentV1("value", C.TYPE_DOUBLE, doubleValue = Double.NaN),
            VoiceCommandArgumentV1("value", C.TYPE_DOUBLE, doubleValue = Double.POSITIVE_INFINITY),
            VoiceCommandArgumentV1("bad name", C.TYPE_BOOLEAN, booleanValue = true),
        )
        for (argument in invalid) {
            err(VoiceCommandValidatorV1.validateRequest(request.copy(arguments = listOf(argument))))
        }
    }

    @Test
    fun rejectsStaleDisabledAndConfirmationRequiredInvocations() {
        err(VoiceCommandValidatorV1.validateInvocation(request, command, "new-revision"))
        err(VoiceCommandValidatorV1.validateInvocation(request.copy(commandId = "other"), command, "revision-1"))
        err(VoiceCommandValidatorV1.validateInvocation(request, command.copy(enabled = false), "revision-1"))
        err(VoiceCommandValidatorV1.validateInvocation(request, command.copy(confirmationRequired = true), "revision-1"))
        err(VoiceCommandValidatorV1.validateInvocation(null, command, "revision-1"))
        err(VoiceCommandValidatorV1.validateInvocation(request, null, "revision-1"))
    }

    @Test
    fun confirmationReviewIsEligibleOnlyAfterAllOtherInvocationChecksPass() {
        val guarded = command.copy(confirmationRequired = true)
        fun issue(value: VoiceCommandRequestV1, target: VoiceCommandV1, revision: String): String {
            val validation = VoiceCommandValidatorV1.validateInvocation(value, target, revision)
            err(validation)
            return (validation as ContractValidationResult.Err).issues.single().code
        }
        assertEquals("confirmation_required", issue(request, guarded, "revision-1"))
        assertEquals("argument_schema", issue(request.copy(arguments = emptyList()), guarded, "revision-1"))
        assertEquals("disabled", issue(request, guarded.copy(enabled = false), "revision-1"))
        assertEquals("stale_command", issue(request, guarded, "new-revision"))
    }

    @Test
    fun enforcesSourceIdentityAndUniqueKnownInputOutputSpecs() {
        ok(VoiceCommandValidatorV1.validateCommand(command.copy(source = C.SOURCE_BUILT_IN, sourcePluginId = null)))
        val invalid = listOf(
            command.copy(source = 42),
            command.copy(source = C.SOURCE_BUILT_IN),
            command.copy(sourcePluginId = null),
            command.copy(sourcePluginId = ""),
            command.copy(arguments = command.arguments + command.arguments.first()),
            command.copy(outputs = command.outputs + command.outputs),
            command.copy(arguments = listOf(command.arguments.first().copy(type = 999))),
            command.copy(outputs = listOf(command.outputs.first().copy(name = "bad name"))),
        )
        for (value in invalid) err(VoiceCommandValidatorV1.validateCommand(value))
    }

    @Test
    fun catalogDistinguishesEmptySuccessFromErrorAndRejectsPartialErrors() {
        ok(VoiceCommandValidatorV1.validateCatalog(VoiceCommandCatalogV1(C.OK, "empty")))
        for (code in listOf(C.UNSUPPORTED, C.UNAUTHORIZED, C.INACTIVE, C.STALE_CATALOG, C.BUSY, C.FAILED)) {
            ok(VoiceCommandValidatorV1.validateCatalog(VoiceCommandCatalogV1(code)))
            err(VoiceCommandValidatorV1.validateCatalog(page.copy(code = code)))
        }
        for (invalid in listOf(
            page.copy(code = C.ACCEPTED),
            page.copy(code = 999),
            page.copy(revision = null),
            page.copy(nextCursor = ""),
            page.copy(commands = emptyList()),
            page.copy(commands = listOf(command, command)),
        )) err(VoiceCommandValidatorV1.validateCatalog(invalid))
    }

    @Test
    fun boundsUtf8TokensCountsAndRejectsMalformedUnicodeWithoutTruncation() {
        val boundary = "\u00e9".repeat(C.MAX_STRING_BYTES / 2)
        ok(VoiceCommandValidatorV1.validateRequest(request.copy(arguments = listOf(
            VoiceCommandArgumentV1("place", C.TYPE_STRING, stringValue = boundary),
        ))))
        for (value in listOf(boundary + "\u00e9", "line\nbreak", "\uD800")) {
            err(VoiceCommandValidatorV1.validateRequest(request.copy(arguments = listOf(
                VoiceCommandArgumentV1("place", C.TYPE_STRING, stringValue = value),
            ))))
        }
        err(VoiceCommandValidatorV1.validateRequest(request.copy(requestId = "x".repeat(C.MAX_TOKEN_BYTES + 1))))
        err(VoiceCommandValidatorV1.validateRequest(request.copy(catalogRevision = "contains space")))
        err(VoiceCommandValidatorV1.validateRequest(request.copy(arguments = List(C.MAX_ARGUMENTS + 1) {
            VoiceCommandArgumentV1("v$it", C.TYPE_BOOLEAN, booleanValue = true)
        })))
        err(VoiceCommandValidatorV1.validateCatalog(page.copy(commands = List(C.MAX_COMMANDS_PER_PAGE + 1) {
            command.copy(commandId = "command-$it")
        })))
        err(VoiceCommandValidatorV1.validateCommand(command.copy(label = "x".repeat(C.MAX_LABEL_BYTES + 1))))
    }

    @Test
    fun serializedPageBudgetAppliesEvenWhenAllIndividualFieldsFit() {
        val specs = List(C.MAX_ARGUMENTS) {
            VoiceCommandArgumentSpecV1("arg$it", "x".repeat(C.MAX_LABEL_BYTES), C.TYPE_STRING, false)
        }
        val large = page.copy(commands = List(C.MAX_COMMANDS_PER_PAGE) {
            command.copy(commandId = "command-$it", arguments = specs)
        })
        val validation = VoiceCommandValidatorV1.validateCatalog(large)
        err(validation)
        assertEquals("payload_size", (validation as ContractValidationResult.Err).issues.single().code)
    }

    @Test
    fun resultsRequireCorrelationKnownCodeAndExactQueryOutputWithProvenance() {
        val invalid = listOf(
            result.copy(requestId = "other"),
            result.copy(commandId = "other"),
            result.copy(code = 999),
            result.copy(code = C.ACCEPTED),
            result.copy(values = emptyList()),
            result.copy(values = result.values + result.values),
            result.copy(values = listOf(VoiceCommandArgumentV1("forecast", C.TYPE_BOOLEAN, booleanValue = true))),
            result.copy(provenance = emptyList()),
            result.copy(provenance = result.provenance + result.provenance),
            result.copy(provenance = listOf(VoiceCommandProvenanceV1("local", "Source", ""))),
            result.copy(message = "x".repeat(C.MAX_MESSAGE_BYTES + 1)),
        )
        for (value in invalid) err(VoiceCommandValidatorV1.validateResult(value, request, command))
        for (code in C.ACCEPTED..C.OUTCOME_UNKNOWN) {
            ok(VoiceCommandValidatorV1.validateResult(
                VoiceCommandResultV1(request.requestId, request.commandId, code), request, command,
            ))
        }
        assertFalse(request.toString().contains("Austin"))
        assertFalse(result.toString().contains("Clear"))
        assertFalse(request.arguments.first().toString().contains("Austin"))
    }

    private inner class RecordingHost : IVoiceCommandHostV1.Stub() {
        var lastCursor: String? = null
        var lastRequest: VoiceCommandRequestV1? = null
        override fun getCatalog(cursor: String?): VoiceCommandCatalogV1 {
            lastCursor = cursor
            return if (cursor == null) page else page.copy(nextCursor = null)
        }
        override fun invoke(request: VoiceCommandRequestV1): VoiceCommandResultV1 {
            lastRequest = request
            return result
        }
    }

    private fun ok(result: ContractValidationResult<*>) = assertTrue(result.toString(), result is ContractValidationResult.Ok)
    private fun err(result: ContractValidationResult<*>) = assertTrue(result.toString(), result is ContractValidationResult.Err)

    private inline fun <reified T : Parcelable> roundTrip(value: T): T {
        val parcel = Parcel.obtain()
        return try {
            value.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            @Suppress("UNCHECKED_CAST")
            val creator = T::class.java.getField("CREATOR").get(null) as Parcelable.Creator<T>
            creator.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }
}
