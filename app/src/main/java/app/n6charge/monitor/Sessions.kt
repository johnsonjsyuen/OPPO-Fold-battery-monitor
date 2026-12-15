package app.n6charge.monitor

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class Sessions : ComponentActivity() {
    private val app get() = application as ChargeApp
    private val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
    private val history = HistoryAdapter()
    private var inspected: Pair<Long, AlertDialog>? = null
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Recording is allowed even if the notification permission was denied.
        begin()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val list = ListView(this).apply {
            setBackgroundColor(Main.BG)
            dividerHeight = dp(6)
        }
        ViewCompat.setOnApplyWindowInsetsListener(list) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left + dp(16), safe.top + dp(18), safe.right + dp(16), safe.bottom + dp(20))
            insets
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun label(value: String, size: Float = 14f, color: Int = Main.MUTED) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            header.addView(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        fun button(value: String) = Button(this).apply {
            text = value
            isAllCaps = false
            setTextColor(Main.MINT)
            header.addView(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val dashboard = intent.getBooleanExtra("dashboard", false)
        button(if (dashboard) "‹   Dashboard" else "‹   Diagnostics").setOnClickListener {
            if (!dashboard) {
                startActivity(Intent(this, Diagnostics::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                ))
            }
            finish()
        }
        val heading = label("Session recorder", 24f, Main.WHITE)
        label("Start just before plugging in. You can turn the screen off. Recording stops at 100%, after 30 seconds unplugged or after 4 hours.")
        val action = button("Start recording")
        action.setOnClickListener {
            when {
                app.capture.recording.value -> startService(Intent(this, Recorder::class.java).setAction("stop"))
                Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> begin()
            }
        }
        val error = label("", color = Main.WHITE).apply { visibility = View.GONE }
        label("Session history", 20f, Main.WHITE)
        val hint = label("Loading sessions…")
        list.addHeaderView(header, null, false)
        list.adapter = history
        list.setOnItemClickListener { parent, _, position, _ ->
            (parent.getItemAtPosition(position) as? Recording)?.let(::inspect)
        }
        setContentView(list)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.capture.recording.collect { running ->
                        heading.text = if (running) "Recording · 1 s samples" else "Session recorder"
                        action.text = if (running) "Stop recording" else "Start recording"
                    }
                }
                launch {
                    app.capture.error.collect { message ->
                        error.text = message
                        error.visibility = if (message.isNullOrBlank()) View.GONE else View.VISIBLE
                    }
                }
                launch {
                    app.store.history().catch {
                        hint.text = "Could not read session history. Check storage and reopen this screen."
                    }.collect { rows ->
                        history.rows = rows
                        history.notifyDataSetChanged()
                        hint.text = if (rows.isEmpty()) "No sessions yet. Record at least 10 percentage points for a capacity estimate."
                            else "Tap a session to inspect its summary. Capacity is an estimate, not a battery health score."
                        inspected?.let { (id, dialog) ->
                            val row = rows.find { it.id == id }
                            if (row == null) dialog.dismiss() else updateSummary(dialog, row)
                        }
                    }
                }
            }
        }
    }

    private fun begin() {
        if (app.capture.recording.value) return
        if (!getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
            toast("Notifications are off. Stop recording here.")
        }
        startForegroundService(Intent(this, Recorder::class.java))
    }

    private fun inspect(row: Recording) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(dates.format(Date(row.started)))
            .setMessage(row.status)
            .setPositiveButton("Close", null)
            .setNegativeButton("Delete") { _, _ -> confirmDelete(row) }
            .setOnDismissListener { if (inspected?.second === it) inspected = null }
            .show()
        inspected = row.id to dialog
        updateSummary(dialog, row)
    }

    private fun updateSummary(dialog: AlertDialog, row: Recording) {
        dialog.setMessage("${row.status}\n\n${row.summary}")
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = row.status != "Recording"
    }

    private fun confirmDelete(row: Recording) {
        AlertDialog.Builder(this)
            .setTitle("Delete this recording?")
            .setMessage("${dates.format(Date(row.started))}\n\nThis deletes the recording and its readings. Learned calibration stays on this phone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    try {
                        app.store.delete(row.id)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        toast("Could not delete this recording.")
                    }
                }
            }.show()
    }

    private inner class HistoryAdapter : BaseAdapter() {
        var rows: List<Recording> = emptyList()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].id
        override fun hasStableIds() = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            val label = convertView as? TextView ?: TextView(this@Sessions).apply {
                textSize = 16f
                setBackgroundColor(Main.PANEL)
                setPadding(dp(12), dp(14), dp(12), dp(14))
            }
            label.setTextColor(if (row.status == "Recording") Main.MINT else Main.WHITE)
            label.text = "${dates.format(Date(row.started))}\n${row.status}"
            return label
        }
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
