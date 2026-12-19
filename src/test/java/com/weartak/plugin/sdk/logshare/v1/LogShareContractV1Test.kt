package com.weartak.plugin.sdk.logshare.v1

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import com.weartak.plugin.sdk.logshare.v1.LogShareContractV1 as C
import com.weartak.plugin.sdk.model.PluginInitParcel
import com.weartak.plugin.sdk.validation.ContractValidationResult
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LogShareContractV1Test {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val context: Context = RuntimeEnvironment.getApplication()
    private val uid get() = context.applicationInfo.uid
    private val request = LogShareRequestV1("request-1", 5)

    @Test
    fun negotiationRequiresExactVersionAndBinderAndDoesNotAlterLegacyInit() {
        val host = RecordingHost()
        val legacy = roundTrip(PluginInitParcel(context.packageName, uid, "plugin"))
        assertNull(C.fromHostExtras(legacy.hostExtras))
        val extras = Bundle().apply {
            putInt(C.EXTRA_VERSION, C.VERSION)
            putBinder(C.EXTRA_CONTROL, host)
        }
        val init = roundTrip(PluginInitParcel(context.packageName, uid, "plugin", extras))
        assertSame(host, C.fromHostExtras(init.hostExtras))
        assertNull(C.fromHostExtras(Bundle(extras).apply { remove(C.EXTRA_VERSION) }))
        assertNull(C.fromHostExtras(Bundle(extras).apply { remove(C.EXTRA_CONTROL) }))
        assertNull(C.fromHostExtras(Bundle(extras).apply { putInt(C.EXTRA_VERSION, 2) }))
        assertNull(C.fromHostExtras(Bundle(extras).apply { putString(C.EXTRA_VERSION, "1") }))
        assertNull(C.fromHostExtras(Bundle(extras).apply { putString(C.EXTRA_CONTROL, "not-a-binder") }))
    }

    @Test
    fun parcelRoundTripsAndProxyCarryDescriptorWithoutChangingExistingWire() {
        val host = RecordingHost()
        val proxy = IPluginLogShareHostV1.Stub.asInterface(object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
                host.transact(code, data, reply, flags)
        })
        assertNotSame(host, proxy)
        val file = temporaryFolder.newFile("log.txt").apply { writeText("hello") }
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use {
            assertEquals(5L, it.statSize)
            assertEquals(C.ACCEPTED, proxy.stage(request, it))
        }
        assertEquals(request, host.request)
        assertTrue(host.receivedDescriptor)
        assertEquals(LogShareStatusV1(request.requestId, C.OK, C.STAGING), proxy.getStatus(request.requestId))
        assertEquals(host.review, proxy.getReview(request.requestId))
        assertEquals(C.TOO_LATE, proxy.cancel(request.requestId))
        assertEquals(request, roundTrip(request))
        assertEquals(host.review, roundTrip(host.review))
        assertEquals(host.status, roundTrip(host.status))
        listOf("stage", "getStatus", "getReview", "cancel").forEachIndexed { index, name ->
            val field = IPluginLogShareHostV1.Stub::class.java.getDeclaredField("TRANSACTION_$name")
            field.isAccessible = true
            assertEquals(android.os.IBinder.FIRST_CALL_TRANSACTION + index, field.getInt(null))
        }
    }

    @Test
    fun requestEnforcesOpaqueIdAndExactSizeBoundsWithoutTruncation() {
        for (size in listOf(1L, C.MAX_LOG_BYTES)) {
            ok(LogShareValidatorV1.validateRequest(request.copy(payloadLengthBytes = size)))
        }
        for (size in listOf(Long.MIN_VALUE, -1L, 0L, C.MAX_LOG_BYTES + 1, Long.MAX_VALUE)) {
            err(LogShareValidatorV1.validateRequest(request.copy(payloadLengthBytes = size)))
        }
        for (id in listOf("", " ", "bad\nid", "bad id", "\uD800", "x".repeat(C.MAX_REQUEST_ID_LENGTH + 1))) {
            err(LogShareValidatorV1.validateRequest(request.copy(requestId = id)))
        }
        ok(LogShareValidatorV1.validateRequest(request.copy(requestId = "x".repeat(C.MAX_REQUEST_ID_LENGTH))))
        err(LogShareValidatorV1.validateRequest(null))
    }

    @Test
    fun statusRequiresCorrelationKnownStateAndNoStateOnErrors() {
        for (state in C.STAGING..C.STAGE_EXPIRED) {
            ok(LogShareValidatorV1.validateStatus(LogShareStatusV1(request.requestId, C.OK, state), request.requestId))
        }
        for (code in listOf(C.INVALID_REQUEST, C.UNAUTHORIZED, C.INACTIVE, C.NOT_FOUND, C.BUSY, C.UNAVAILABLE, C.FAILED)) {
            ok(LogShareValidatorV1.validateStatus(LogShareStatusV1(request.requestId, code), request.requestId))
            err(LogShareValidatorV1.validateStatus(LogShareStatusV1(request.requestId, code, C.RECEIVED), request.requestId))
        }
        for (status in listOf(
            LogShareStatusV1("other", C.OK, C.READY),
            LogShareStatusV1(request.requestId, C.OK, C.STATE_NONE),
            LogShareStatusV1(request.requestId, C.OK, 99),
            LogShareStatusV1(request.requestId, 99, C.STATE_NONE),
            LogShareStatusV1(request.requestId, C.TOO_LATE, C.STATE_NONE),
        )) err(LogShareValidatorV1.validateStatus(status, request.requestId))
        err(LogShareValidatorV1.validateStatus(null, request.requestId))
    }

    @Test
    fun reviewErrorNeverCarriesIntentOrExpiryAndSuccessMustBeCorrelated() {
        for (code in listOf(
            C.UNSUPPORTED, C.INVALID_REQUEST, C.UNAUTHORIZED, C.INACTIVE, C.NOT_FOUND,
            C.NOT_READY, C.EXPIRED, C.BUSY, C.UNAVAILABLE, C.FAILED,
        )) {
            ok(validate(LogShareReviewV1(request.requestId, code)))
            err(validate(success().copy(code = code)))
        }
        for (invalid in listOf(
            success().copy(requestId = "other"),
            success().copy(reviewIntent = null),
            success().copy(code = 99),
            success().copy(code = C.TOO_LATE),
            LogShareReviewV1(request.requestId, C.NOT_READY, expiresAtElapsedRealtimeMillis = 1),
            LogShareReviewV1(request.requestId, C.NOT_FOUND, reviewIntent = capability()),
        )) err(validate(invalid))
        err(validate(null))
        assertFalse(success().toString().contains("PendingIntent{"))
    }

    @Test
    fun reviewChecksExpiryCreatorImmutabilityAndActivityType() {
        ok(validate(success().copy(expiresAtElapsedRealtimeMillis = 101)))
        ok(validate(success()))
        for (expiry in listOf(0L, 100L, C.MAX_STAGE_LIFETIME_MS + 101, Long.MAX_VALUE)) {
            err(validate(success().copy(expiresAtElapsedRealtimeMillis = expiry)))
        }
        err(validate(success(), now = -1))
        err(LogShareValidatorV1.validateReview(success(), request.requestId, "other.host", uid, 100))
        err(LogShareValidatorV1.validateReview(success(), request.requestId, context.packageName, uid + 1, 100))
        val mutable = validate(success().copy(reviewIntent = capability(mutable = true)))
        err(mutable)
        assertEquals("review_intent", (mutable as ContractValidationResult.Err).issues.single().code)
        val broadcast = attributed(PendingIntent.getBroadcast(
            context, 2, Intent("test.LOG_REVIEW"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
        ))
        val notActivity = validate(success().copy(reviewIntent = broadcast))
        err(notActivity)
        assertEquals("review_intent", (notActivity as ContractValidationResult.Err).issues.single().code)
    }

    @Test
    @Config(sdk = [30])
    fun olderPlatformRejectsUnverifiableSuccessButCanReadErrors() {
        val validation = validate(success())
        err(validation)
        assertEquals("review_platform", (validation as ContractValidationResult.Err).issues.single().code)
        ok(validate(LogShareReviewV1(request.requestId, C.UNSUPPORTED)))
    }

    private fun validate(review: LogShareReviewV1?, now: Long = 100) =
        LogShareValidatorV1.validateReview(review, request.requestId, context.packageName, uid, now)

    private fun success() = LogShareReviewV1(
        request.requestId, C.OK, capability(), 100 + C.MAX_STAGE_LIFETIME_MS,
    )

    private fun capability(mutable: Boolean = false): PendingIntent {
        val intent = Intent().setClassName(context.packageName, "${context.packageName}.LogReviewActivity")
            .setAction(if (mutable) "test.MUTABLE" else "test.LOG_REVIEW")
        val flags = PendingIntent.FLAG_ONE_SHOT or
            if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return attributed(PendingIntent.getActivity(context, 1, intent, flags))
    }

    private fun attributed(pendingIntent: PendingIntent): PendingIntent = pendingIntent.apply {
        shadowOf(this).setCreatorPackage(context.packageName)
        shadowOf(this).setCreatorUid(uid)
    }

    /** Wire-only fake; not host consent, actual transfer, or delivery verification. */
    private inner class RecordingHost : IPluginLogShareHostV1.Stub() {
        var request: LogShareRequestV1? = null
        var receivedDescriptor = false
        val status = LogShareStatusV1(this@LogShareContractV1Test.request.requestId, C.OK, C.STAGING)
        val review = success()
        override fun stage(request: LogShareRequestV1, payload: ParcelFileDescriptor): Int {
            this.request = request
            // Robolectric cannot access a descriptor after it is unmarshalled from a Parcel.
            receivedDescriptor = true
            return C.ACCEPTED
        }
        override fun getStatus(requestId: String): LogShareStatusV1 = status
        override fun getReview(requestId: String): LogShareReviewV1 = review
        override fun cancel(requestId: String): Int = C.TOO_LATE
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
