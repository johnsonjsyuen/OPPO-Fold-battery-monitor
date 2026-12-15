package app.n6charge.monitor

import android.app.Application
import android.content.*
import android.os.*
import android.os.BatteryManager.*
import android.widget.Toast
import androidx.room.Room
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.function.Consumer

class ChargeApp : Application() {
    internal val store by lazy {
        Store(Room.databaseBuilder(this, ChargeDatabase::class.java, "charge.db").build())
    }
    val capture by lazy { Capture(this, store) }
    override fun onCreate() {
        super.onCreate()
        capture.initialize()
    }
}

class Reading internal constructor(i: Intent, bm: BatteryManager, pm: PowerManager,
                                   @JvmField val now: Long, val age: Long) {
    private fun Intent.value(key: String, fallback: Int = 0) = getIntExtra(key, fallback)
    @JvmField val pct = i.value(EXTRA_LEVEL, -1).let { level ->
        val scale = i.value(EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) -1 else Math.round(level * 100f / scale).coerceAtMost(100)
    }
    @JvmField val plug = i.value(EXTRA_PLUGGED)
    @JvmField val status = i.value(EXTRA_STATUS)
    @JvmField val temp = i.value(EXTRA_TEMPERATURE, Int.MIN_VALUE)
    @JvmField val cycles = i.value("android.os.extra.CYCLE_COUNT", -1)
    @JvmField val maxMv = i.value("max_charging_voltage")
    @JvmField val maxMa = i.value("max_charging_current")
    val mv = i.value(EXTRA_VOLTAGE)
    @JvmField val volts = mv / 1000.0
    @JvmField val raw = bm.getIntProperty(BATTERY_PROPERTY_CURRENT_NOW)
    @JvmField val charge = bm.getIntProperty(BATTERY_PROPERTY_CHARGE_COUNTER)
    @JvmField val power = Meter.live(raw, volts)
    val interactive = pm.isInteractive
    val charging = plug != 0 && status == BATTERY_STATUS_CHARGING && pct in 0..99
}

class Frame internal constructor(
    @JvmField val reading: Reading, @JvmField val factor: Double,
    @JvmField val eta: Long, @JvmField val androidEta: Boolean,
    @JvmField val confidence: String, @JvmField val report: String,
    @JvmField val recording: Boolean, meter: Meter
) {
    @JvmField val elapsed = meter.elapsed
    @JvmField val gain = meter.gain
    @JvmField val anchored = meter.anchored
    @JvmField val average = meter.average
    @JvmField val sensor = meter.sensor
}

/** Commands, observations, model updates and commits share one worker. Only one tick is queued. */
class Capture internal constructor(private val app: Application, private val store: Store) {
    private val worker = Handler(HandlerThread("Battery capture").apply { start() }.looper)
    private val ui = Handler(Looper.getMainLooper())
    private val battery = app.getSystemService(BatteryManager::class.java)!!
    private val power = app.getSystemService(PowerManager::class.java)!!
    private val running = MutableStateFlow(false)
    val recording = running.asStateFlow()
    private val failure = MutableStateFlow<String?>(null)
    val error = failure.asStateFlow()
    private val clients = mutableMapOf<Consumer<Frame>, Boolean>()
    private var latest: Intent? = null
    private var received = 0L
    private var listening = false
    private val live = Meter()
    private var previousPlug = 0
    private var model = Calibration()
    private var ready = false
    private var run: Run? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            latest = intent
            received = SystemClock.elapsedRealtime()
        }
    }

    private inner class Run(val id: Long, var done: Runnable) : Session.Model {
        val session = Session(this)
        val start = SystemClock.elapsedRealtime()
        var now = start
        var connected = false
        var unplugged: Long? = null
        override fun observe(charging: Boolean, pct: Int, q: Int, v: Double, watts: Double): Double {
            if (charging) model.sample(1, now, pct, q, v, watts) else model.clearWindow()
            return factor(pct)
        }
        override fun forecast(meter: Meter, pct: Int, q: Int) = model.forecast(meter, pct, q)

        fun append(r: Reading) {
            now = r.now
            val elapsed = now - start
            val result = session.add(elapsed, r.pct, r.plug, r.status, r.charging, r.interactive,
                r.temp, r.mv, r.raw, r.charge)
            val sample = with(result) {
                Sample(id, session.rows.toLong(), elapsed, r.pct.takeIf { it >= 0 }, r.plug, r.status,
                    r.interactive, r.temp.takeUnless { it == Int.MIN_VALUE }, r.mv.takeIf { it > 0 },
                    r.raw.takeUnless { it == Int.MIN_VALUE }, r.charge.takeIf { it > 0 },
                    r.maxMv.takeIf { it > 0 }, r.maxMa.takeIf { it > 0 }, r.age, multiplier,
                    displayW.takeIf { it.isFinite() }, sensorW.takeIf { it.isFinite() }, eta.takeIf { it >= 0 },
                    delta.takeIf { it > 0 }, interval.takeIf { it > 0 }, counterW.takeIf { it.isFinite() },
                    matchedW.takeIf { it.isFinite() }, mixed.takeIf { interval > 0 }, active, paused, gaps)
            }
            store.append(sample, session.summary(), model.takeIf { it.changed })
            model.changed = false
            if (r.plug != 0) { connected = true; unplugged = null }
            else if (unplugged == null) unplugged = now
            if (r.pct == 100) finish("Full")
            else if (now - (unplugged ?: now) >= (if (connected) 30000L else 300000L)) finish("Unplugged")
        }
    }

    internal fun initialize() { worker.post { guarded { prepare() } } }
    private fun prepare() {
        if (ready) return
        store.recover()
        model = store.restore()
        ready = true
    }
    private fun guarded(action: () -> Unit) {
        try { action() } catch (e: Exception) {
            android.util.Log.e("N6Charge", "Capture failed", e)
            val message = "Capture interrupted. Check available storage and retry."
            failure.value = message
            ui.post { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
            ready = false
            runCatching { finish("Failed") }
            stopListening()
        }
    }
    fun reset() { worker.post { guarded {
        prepare()
        val fresh = Calibration()
        store.save(fresh)
        model = fresh
        failure.value = null
        listen()
    } } }
    fun subscribe(client: Consumer<Frame>, learn: Boolean) { worker.post { guarded {
        clients[client] = learn
        prepare()
        listen()
    } } }
    fun unsubscribe(client: Consumer<Frame>) { worker.post {
        clients.remove(client)
        if (clients.isEmpty() && run == null) stopListening()
    } }
    fun start(done: Runnable) { worker.post { guarded {
        run?.let { current ->
            current.done = done
            return@guarded
        }
        try {
            prepare()
            run = Run(store.start(), done)
        } catch (e: Exception) { ui.post(done); throw e }
        running.value = true
        failure.value = null
        listen()
    } } }
    fun stop(done: Runnable) { worker.post { guarded {
        if (run?.done === done) finish("Stopped")
    } } }
    private fun finish(reason: String) {
        val current = run ?: return
        try { store.end(current.id, reason) } finally {
            run = null
            running.value = false
            ui.post(current.done)
            if (clients.isEmpty()) stopListening()
        }
    }
    private fun listen() {
        if (listening || (clients.isEmpty() && run == null)) return
        latest = app.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), null, worker)
        listening = true
        received = SystemClock.elapsedRealtime()
        worker.post(tick)
    }
    private fun stopListening() {
        worker.removeCallbacks(tick)
        if (listening) app.unregisterReceiver(receiver)
        listening = false
        latest = null
        live.reset()
        model.clearWindow()
    }
    private val tick = object : Runnable {
        override fun run() = guarded {
            val now = SystemClock.elapsedRealtime()
            if (run?.let { now - it.start >= 14400000L } == true) finish("Four-hour limit")
            latest?.let { process(Reading(it, battery, power, now, now - received)) }
            if (listening) worker.postDelayed(this, (now + 1000 - SystemClock.elapsedRealtime()).coerceAtLeast(100))
        }
    }
    private fun factor(pct: Int) = model.stats[Calibration.band(pct)].factor()
    private fun process(r: Reading) {
        val current = run
        if (current != null) current.append(r)
        else if (clients.containsValue(true)) {
            if (r.charging) model.sample(0, r.now, r.pct, r.charge, r.volts, r.power) else model.clearWindow()
            if (model.changed) { store.save(model); model.changed = false }
        }
        if (clients.isEmpty()) return
        if (r.plug != previousPlug) live.reset()
        previousPlug = r.plug
        live.update(r.charging, r.charge, r.now, r.volts, r.power)
        var eta = model.forecast(live, r.pct, r.charge)
        var fallback = false
        if (eta < 0 && r.charging && clients.containsValue(true)) {
            val ms = runCatching { battery.computeChargeTimeRemaining() }.getOrDefault(-1L)
            if (ms in 1L until 86400000L) { eta = Math.round(ms / 60000.0); fallback = true }
        }
        val band = Calibration.band(r.pct)
        val stats = model.stats[band]
        val matched = stats.duration + if (model.range == band) model.blockMs else 0
        val confidence = String.format(Locale.US, "Auto · %s · %d:%02d matched", stats.confidence(), matched / 60000, matched / 1000 % 60)
        val report = model.stats.indices.joinToString("\n", "Calibration confidence · saved minutes:seconds\n", "\nUpdates after 60 s of matched readings.") {
            (if (it == band) "› " else "   ") + Calibration.labels[it] + "   " + model.stats[it].info()
        }
        val frame = Frame(r, factor(r.pct), eta, fallback, confidence, report, running.value, live)
        val targets = clients.keys.toList()
        ui.post { targets.forEach { it.accept(frame) } }
    }
}
