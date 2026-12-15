package com.weartak.plugin.sdk.takgpt.v1

import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import com.weartak.plugin.sdk.model.PluginInitParcel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TakGptContractV1Test {
    @Test
    fun legacyAndNegotiatedExtrasSurviveParceling() {
        val host = RecordingHost()
        val extras = Bundle().apply {
            putInt(TakGptContractV1.EXTRA_VERSION, TakGptContractV1.VERSION)
            putBinder(TakGptContractV1.EXTRA_CONTROL, host)
        }
        val legacy = roundTrip(PluginInitParcel("host", 123, "plugin"))
        assertEquals(0, legacy.hostExtras.getInt(TakGptContractV1.EXTRA_VERSION))
        assertNull(legacy.hostExtras.getBinder(TakGptContractV1.EXTRA_CONTROL))
        val init = roundTrip(PluginInitParcel("host", 123, "plugin", extras))
        assertEquals(TakGptContractV1.VERSION, init.hostExtras.getInt(TakGptContractV1.EXTRA_VERSION))
        assertSame(host, ITakGptHostV1.Stub.asInterface(init.hostExtras.getBinder(TakGptContractV1.EXTRA_CONTROL)))
    }

    @Test
    fun generatedProxyCarriesStateAndNavigationResult() {
        val host = RecordingHost()
        val proxy = ITakGptHostV1.Stub.asInterface(object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
                host.transact(code, data, reply, flags)
        })
        assertEquals(TakGptStateV1(TakGptContractV1.STATE_SELECTION_REQUIRED), proxy.state)
        assertEquals(TakGptContractV1.RESULT_SELECTION_REQUIRED, proxy.openChat())
    }

    private class RecordingHost : ITakGptHostV1.Stub() {
        override fun getState() = TakGptStateV1(TakGptContractV1.STATE_SELECTION_REQUIRED)
        override fun openChat() = TakGptContractV1.RESULT_SELECTION_REQUIRED
    }

    private fun roundTrip(value: PluginInitParcel): PluginInitParcel {
        val parcel = Parcel.obtain()
        return try {
            value.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            @Suppress("UNCHECKED_CAST")
            val creator = PluginInitParcel::class.java.getField("CREATOR").get(null) as Parcelable.Creator<PluginInitParcel>
            creator.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }
}
