package app.n6charge.monitor

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class StoreTest {
    @Test fun freshStartRecoveryAndIndependentDeletion() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, ChargeDatabase::class.java).allowMainThreadQueries().build()
        try {
            val store = Store(db)
            assertTrue(store.history().first().isEmpty())
            assertEquals(1.91, store.restore().stats[0].factor(), 0.0)
            val first = store.start()
            assertTrue(runCatching { store.start() }.isFailure)
            val model = Calibration().apply {
                stats[0].accept(60000, 300000.0, 600000.0)
                speed[2] = 0.4; seen[2] = 60000
            }
            val sample = Sample(first, 1, 0, 70, 1, 2, true, 310, 4100, null, null,
                null, null, 0, 1.91, null, null, null, null, null, null, null, null, 0, 0, 0)
            store.append(sample, "first tick", model)
            assertTrue(runCatching { store.append(sample, "duplicate", Calibration()) }.isFailure)
            assertEquals("first tick", store.history().first().single().summary)
            store.recover()
            assertTrue(runCatching { store.append(sample.copy(sequence = 2), "late", Calibration()) }.isFailure)
            fun count() = db.openHelper.readableDatabase.query("SELECT count(*) FROM Sample").use {
                it.moveToFirst(); it.getInt(0)
            }
            assertEquals(1, count())
            val second = store.start()
            store.delete(second)
            assertEquals(listOf("Recording", "Interrupted"), store.history().first().map { it.status })
            store.delete(first)
            assertEquals(0, count())
            assertEquals(second, store.history().first().single().id)
            assertEquals(2.0, store.restore().stats[0].factor(), 0.0)
            assertEquals(0.4, store.restore().speed[2], 0.0)
            store.save(Calibration())
            assertEquals(1.91, store.restore().stats[0].factor(), 0.0)
            assertEquals(second, store.history().first().single().id)
        } finally { db.close() }
    }
}
