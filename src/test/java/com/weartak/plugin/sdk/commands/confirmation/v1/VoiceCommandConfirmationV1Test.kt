package com.weartak.plugin.sdk.commands.confirmation.v1

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import com.weartak.plugin.sdk.commands.confirmation.v1.VoiceCommandConfirmationContractV1 as C
import com.weartak.plugin.sdk.commands.v1.VoiceCommandContractV1 as V
import com.weartak.plugin.sdk.commands.v1.VoiceCommandRequestV1
import com.weartak.plugin.sdk.commands.v1.VoiceCommandV1
import com.weartak.plugin.sdk.model.PluginInitParcel
import com.weartak.plugin.sdk.validation.ContractValidationResult
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceCommandConfirmationV1Test {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val command = VoiceCommandV1(
        "host:alert", V.SOURCE_BUILT_IN, null, "WearTAK", "Send alert",
        confirmationRequired = true,
    )
    private val request = VoiceCommandRequestV1("request-1", "revision-1", command.commandId)
    private val policy = VoiceCommandPolicyV1(command.commandId, request.catalogRevision, C.OK, C.RISK_ALERT)
    private val hostUid get() = context.applicationInfo.uid

    @Test
    fun extensionNegotiationRequiresBothExactVersionsAndBindersAndSurvivesLegacyInit() {
        val host = RecordingHost()
        val extras = Bundle().apply {
            putInt(V.EXTRA_VERSION, V.VERSION)
            putBinder(V.EXTRA_CONTROL, Binder())
            putInt(C.EXTRA_VERSION, C.VERSION)
            putBinder(C.EXTRA_CONTROL, host)
        }
        val init = roundTrip(PluginInitParcel(context.packageName, hostUid, "plugin", extras))
        assertSame(host, C.fromHostExtras(init.hostExtras))
        assertNull(C.fromHostExtras(Bundle()))
        for (key in listOf(V.EXTRA_VERSION, V.EXTRA_CONTROL, C.EXTRA_VERSION, C.EXTRA_CONTROL)) {
            val missing = Bundle(extras).apply { remove(key) }
            assertNull(C.fromHostExtras(missing))
        }
        extras.putInt(C.EXTRA_VERSION, 2)
        assertNull(C.fromHostExtras(extras))
        extras.putString(C.EXTRA_VERSION, "1")
        assertNull(C.fromHostExtras(extras))
        extras.putInt(C.EXTRA_VERSION, 1)
        extras.putString(C.EXTRA_CONTROL, "not-a-binder")
        assertNull(C.fromHostExtras(extras))
    }

    @Test
    fun parcelAndGeneratedRemoteProxyPreservePolicyCapabilityExpiryAndOptInResult() {
        val host = RecordingHost()
        val proxy = IVoiceCommandConfirmationHostV1.Stub.asInterface(object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
                host.transact(code, data, reply, flags)
        })
        assertNotSame(host, proxy)
        assertEquals(C.OK, proxy.enableInContext())
        assertEquals(policy, proxy.getPolicy(command.commandId, request.catalogRevision))
        assertEquals(command.commandId to request.catalogRevision, host.policyLookup)
        val launch = proxy.getLaunch(request.requestId)
        assertEquals(request.requestId, host.requestLookup)
        assertEquals(host.launch, launch)
        assertEquals(launch, roundTrip(launch))
        assertEquals(policy, roundTrip(policy))
        assertEquals(C.MAX_LIFETIME_MS + 100, launch.expiresAtElapsedRealtimeMillis)
        ok(VoiceCommandConfirmationValidatorV1.validatePolicy(policy, command, request.catalogRevision))
        ok(validate(launch))
        assertFalse(launch.toString().contains("PendingIntent{"))
    }

    @Test
    fun hostPolicyConfirmsOnlyAlertsAndDeletionsAndRejectsUnknownOrContradictoryRisk() {
        for (risk in listOf(C.RISK_ALERT, C.RISK_DELETION, C.RISK_ALL)) {
            ok(VoiceCommandConfirmationValidatorV1.validatePolicy(policy.copy(riskFlags = risk), command, request.catalogRevision))
        }
        val routine = command.copy(confirmationRequired = false)
        ok(VoiceCommandConfirmationValidatorV1.validatePolicy(
            policy.copy(riskFlags = C.RISK_ROUTINE), routine, request.catalogRevision,
        ))
        for (invalid in listOf(
            policy.copy(riskFlags = C.RISK_UNCLASSIFIED),
            policy.copy(riskFlags = 4),
            policy.copy(riskFlags = C.RISK_ROUTINE),
            policy.copy(commandId = "other"),
            policy.copy(catalogRevision = "old-revision"),
            policy.copy(code = 999),
            policy.copy(code = C.EXPIRED),
        )) err(VoiceCommandConfirmationValidatorV1.validatePolicy(invalid, command, request.catalogRevision))
        err(VoiceCommandConfirmationValidatorV1.validatePolicy(policy, command.copy(readOnly = true), request.catalogRevision))
        err(VoiceCommandConfirmationValidatorV1.validatePolicy(policy, routine, request.catalogRevision))
        try {
            C.requiresConfirmation(C.RISK_UNCLASSIFIED)
            fail("Unknown risk must not silently become routine")
        } catch (_: IllegalArgumentException) {
            // Expected explicit rejection.
        }
    }

    @Test
    fun policyErrorsNeverClaimClassificationAndLaunchErrorsNeverCarryCapability() {
        for (code in listOf(
            C.UNSUPPORTED, C.UNAUTHORIZED, C.INACTIVE, C.INVALID_REQUEST,
            C.NOT_FOUND, C.STALE_CATALOG, C.BUSY, C.FAILED, C.UNCLASSIFIED,
        )) {
            ok(VoiceCommandConfirmationValidatorV1.validatePolicy(
                policy.copy(code = code, riskFlags = C.RISK_UNCLASSIFIED), command, request.catalogRevision,
            ))
            err(VoiceCommandConfirmationValidatorV1.validatePolicy(
                policy.copy(code = code), command, request.catalogRevision,
            ))
        }
        for (code in listOf(
            C.UNSUPPORTED, C.UNAUTHORIZED, C.INACTIVE, C.INVALID_REQUEST, C.NOT_FOUND,
            C.STALE_CATALOG, C.BUSY, C.FAILED, C.EXPIRED, C.CONSUMED, C.UNCLASSIFIED,
        )) {
            ok(validate(VoiceCommandConfirmationLaunchV1(request.requestId, code)))
            err(validate(success().copy(code = code)))
        }
    }

    @Test
    fun launchRequiresMatchingRequestCommandCompletePayloadAndKnownStatus() {
        val launch = success()
        for (invalid in listOf(
            launch.copy(requestId = "other"),
            launch.copy(commandId = "other"),
            launch.copy(commandId = null),
            launch.copy(pendingIntent = null),
            launch.copy(code = 999),
            launch.copy(code = V.ACCEPTED),
            launch.copy(code = V.CONFIRMATION_REQUIRED),
        )) err(validate(invalid))
        err(validate(null))
        for (invalid in listOf(
            VoiceCommandConfirmationLaunchV1(request.requestId, C.EXPIRED, commandId = command.commandId),
            VoiceCommandConfirmationLaunchV1(request.requestId, C.CONSUMED, pendingIntent = capability()),
            VoiceCommandConfirmationLaunchV1(request.requestId, C.NOT_FOUND, expiresAtElapsedRealtimeMillis = 1),
        )) err(validate(invalid))
    }

    @Test
    fun monotonicExpiryRejectsExpiredOversizedAndOverflowingDeadlines() {
        ok(validate(success().copy(expiresAtElapsedRealtimeMillis = 101)))
        ok(validate(success().copy(expiresAtElapsedRealtimeMillis = 100 + C.MAX_LIFETIME_MS)))
        for (expiry in listOf(0L, 99L, 100L, 101 + C.MAX_LIFETIME_MS, Long.MAX_VALUE)) {
            err(validate(success().copy(expiresAtElapsedRealtimeMillis = expiry)))
        }
        err(validate(success(), now = -1))
    }

    @Test
    fun rejectsForeignCreatorMutableAndNonActivityCapabilities() {
        err(VoiceCommandConfirmationValidatorV1.validateLaunch(success(), request, "different.host", hostUid, 100))
        err(VoiceCommandConfirmationValidatorV1.validateLaunch(success(), request, context.packageName, hostUid + 1, 100))
        val mutable = validate(success().copy(pendingIntent = capability(mutable = true)))
        err(mutable)
        assertEquals("launch_capability", (mutable as ContractValidationResult.Err).issues.single().code)
        val broadcast = attributed(PendingIntent.getBroadcast(
            context, 2, Intent("test.CONFIRM"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
        ))
        val nonActivity = validate(success().copy(pendingIntent = broadcast))
        err(nonActivity)
        assertEquals("launch_capability", (nonActivity as ContractValidationResult.Err).issues.single().code)
    }

    @Test
    @Config(sdk = [30])
    fun api30ExplicitlyRejectsUnverifiableLaunchButStillAcceptsFailureResults() {
        val validation = validate(success())
        err(validation)
        assertEquals("launch_platform", (validation as ContractValidationResult.Err).issues.single().code)
        ok(validate(VoiceCommandConfirmationLaunchV1(request.requestId, C.UNSUPPORTED)))
    }

    private fun validate(launch: VoiceCommandConfirmationLaunchV1?, now: Long = 100) =
        VoiceCommandConfirmationValidatorV1.validateLaunch(launch, request, context.packageName, hostUid, now)

    private fun success() = VoiceCommandConfirmationLaunchV1(
        request.requestId, C.OK, command.commandId, capability(), 100 + C.MAX_LIFETIME_MS,
    )

    private fun capability(mutable: Boolean = false): PendingIntent {
        val intent = Intent().setClassName(context.packageName, "${context.packageName}.ConfirmationActivity")
            .setAction(if (mutable) "test.MUTABLE" else "test.CONFIRM")
        val flags = PendingIntent.FLAG_ONE_SHOT or
            if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return attributed(PendingIntent.getActivity(context, 1, intent, flags))
    }

    private fun attributed(pendingIntent: PendingIntent): PendingIntent = pendingIntent.apply {
        shadowOf(this).setCreatorPackage(context.packageName)
        shadowOf(this).setCreatorUid(hostUid)
    }

    private inner class RecordingHost : IVoiceCommandConfirmationHostV1.Stub() {
        var policyLookup: Pair<String, String>? = null
        var requestLookup: String? = null
        val launch = success()
        override fun getPolicy(commandId: String, catalogRevision: String): VoiceCommandPolicyV1 {
            policyLookup = commandId to catalogRevision
            return policy
        }
        override fun getLaunch(requestId: String): VoiceCommandConfirmationLaunchV1 {
            requestLookup = requestId
            return launch
        }
        override fun enableInContext() = C.OK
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
