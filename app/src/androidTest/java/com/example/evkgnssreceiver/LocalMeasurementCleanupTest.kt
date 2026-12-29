package com.example.evkgnssreceiver

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalMeasurementCleanupTest {
    @Test
    fun clearAcknowledgedKeepsPendingMeasurementsInOrder() = withTestStore { store ->
        val confirmed = store.append("acknowledged")
        store.append("first pending")
        store.append("second pending")
        store.acknowledge(confirmed)

        assertEquals(1, store.clear(MeasurementClearScope.ACKNOWLEDGED))
        store.compact()
        assertEquals(LocalMeasurementStore.Counts(2, 0), store.counts())
        val firstPending = requireNotNull(store.nextPending())
        assertEquals("first pending", firstPending.payload)
        store.acknowledge(firstPending)
        assertEquals("second pending", store.nextPending()?.payload)
    }

    @Test
    fun clearAllRemovesBothAcknowledgedAndPendingMeasurements() = withTestStore { store ->
        val confirmed = store.append("acknowledged")
        store.append("pending")
        store.acknowledge(confirmed)

        assertEquals(2, store.clear(MeasurementClearScope.ALL))
        assertEquals(LocalMeasurementStore.Counts(0, 0), store.counts())
        assertNull(store.nextPending())
    }

    @Test
    fun replayUsesTheOriginalPayloadAndSkipsLiveAcknowledgedRows() = withTestStore { store ->
        val confirmed = store.append(JSONObject().put("record_id", "already-confirmed").toString())
        val unconfirmed = store.append(JSONObject().put("record_id", "needs-replay").toString())
        assertTrue(store.acknowledge(confirmed))
        assertFalse(store.acknowledge(confirmed))
        assertEquals(LocalMeasurementStore.Counts(1, 1), store.counts())

        val replayed = mutableListOf<String>()
        assertTrue(replayMeasurements(store::nextPending, { payload ->
            replayed.add(payload)
        }, { row ->
            assertTrue(store.acknowledge(row))
        }))
        assertEquals(listOf(unconfirmed.payload), replayed)
        assertEquals(LocalMeasurementStore.Counts(0, 2), store.counts())
    }

    @Test
    fun delayedAcknowledgementCannotMarkAnotherPayloadAsSent() = withTestStore { store ->
        val oldRow = store.append("old payload")
        store.clear(MeasurementClearScope.ALL)
        val current = store.append("new payload")
        assertFalse(store.acknowledge(PendingMeasurement(current.id, oldRow.payload)))
        assertEquals(current, store.nextPending())
    }

    private fun withTestStore(test: (LocalMeasurementStore) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "cleanup-test-${UUID.randomUUID()}.db"
        try {
            LocalMeasurementStore(context, databaseName).use(test)
        } finally {
            context.deleteDatabase(databaseName)
        }
    }
}
