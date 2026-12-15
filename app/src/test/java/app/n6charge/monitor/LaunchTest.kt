package app.n6charge.monitor

import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import kotlinx.coroutines.withTimeout
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchTest {
    @Test fun repeatedStartsCommitOneSessionAndStopRetainsItsSummary() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ChargeApp
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_PLUGGED, 1)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            putExtra(BatteryManager.EXTRA_LEVEL, 58)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_VOLTAGE, 4000)
        })
        val done = Runnable {}
        val firstCommand = Runnable {}
        app.capture.start(firstCommand)
        app.capture.start(done)
        app.capture.stop(firstCommand)
        try {
            runBlocking {
                withTimeout(5000) { app.store.history().first { it.singleOrNull()?.summary?.contains("58%") == true } }
            }
        } finally { app.capture.stop(done) }
        val row = runBlocking {
            withTimeout(5000) { app.store.history().first { it.singleOrNull()?.status == "Stopped" } }.single()
        }
        assertTrue(row.summary.contains("58%"))
        assertNull(app.capture.error.value)
    }

    @Test fun navigatingAndRecreatingScreensDoesNotRecord() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ChargeApp
        Robolectric.buildActivity(Main::class.java).setup().use { it.recreate() }
        Robolectric.buildActivity(Sessions::class.java).setup().use { it.recreate() }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(app.capture.recording.value)
        assertNull(app.capture.error.value)
        assertTrue(runBlocking { app.store.history().first() }.isEmpty())
    }
}
