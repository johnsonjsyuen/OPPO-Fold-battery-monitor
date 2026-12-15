package app.n6charge.monitor

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(indices = [Index(value = ["active"], unique = true)])
internal data class Recording(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val started: Long = System.currentTimeMillis(),
    val ended: Long? = null,
    val status: String = "Recording",
    val active: Boolean? = true,
    val summary: String = "Waiting for battery data",
    val algorithm: Int = 1
)

// One interval can end on a tick. Keeping it on that row makes the write atomic
// and avoids a second table for sparse interval values.
@Entity(primaryKeys = ["recordingId", "sequence"], foreignKeys = [ForeignKey(
    entity = Recording::class, parentColumns = ["id"], childColumns = ["recordingId"],
    onDelete = ForeignKey.CASCADE
)])
internal data class Sample(
    val recordingId: Long, val sequence: Long, val elapsed: Long,
    val level: Int?, val plug: Int, val status: Int, val interactive: Boolean,
    val temperatureTenths: Int?, val voltageMv: Int?, val currentRaw: Int?, val chargeUah: Int?,
    val limitUv: Int?, val limitUa: Int?, val broadcastAge: Long,
    val multiplier: Double, val displayW: Double?, val sensorW: Double?, val etaMinutes: Long?,
    val deltaUah: Int?, val intervalMs: Long?, val counterW: Double?, val matchedW: Double?,
    val mixedScreen: Boolean?, val activeMs: Long, val pausedMs: Long, val gapMs: Long
)

@Entity internal data class Band(
    @PrimaryKey val band: Int, val sensor: Double, val counter: Double,
    val mean: Double, val m2: Double, val duration: Long, val blocks: Int
)
@Entity internal data class Taper(@PrimaryKey val lower: Int, val speed: Double, val seen: Long)

@Dao internal interface ChargeDao {
    @Insert fun start(recording: Recording): Long
    @Insert fun insert(sample: Sample)
    @Query("SELECT * FROM Recording ORDER BY id DESC") fun history(): Flow<List<Recording>>
    @Query("UPDATE Recording SET summary=:summary WHERE id=:id AND active=1")
    fun progress(id: Long, summary: String): Int
    @Query("UPDATE Recording SET active=NULL, status=:status, ended=:ended WHERE id=:id AND active=1")
    fun end(id: Long, status: String, ended: Long)
    @Query("UPDATE Recording SET active=NULL, status='Interrupted' WHERE active=1") fun recover()
    @Query("DELETE FROM Recording WHERE id=:id AND active IS NULL") suspend fun delete(id: Long)
    @Query("SELECT * FROM Band") fun bands(): List<Band>
    @Query("SELECT * FROM Taper") fun taper(): List<Taper>
    @Upsert fun saveBands(rows: List<Band>)
    @Upsert fun saveTaper(rows: List<Taper>)
}

@Database(entities = [Recording::class, Sample::class, Band::class, Taper::class], version = 1)
internal abstract class ChargeDatabase : RoomDatabase() {
    abstract fun dao(): ChargeDao
}

// All synchronous calls run on the capture worker. UI clients only collect or delete.
internal class Store(private val db: ChargeDatabase) {
    private val dao = db.dao()
    fun history() = dao.history()
    suspend fun delete(id: Long) = dao.delete(id)
    fun start() = dao.start(Recording())
    fun recover() = dao.recover()
    fun end(id: Long, status: String) = dao.end(id, status, System.currentTimeMillis())

    fun append(sample: Sample, summary: String, changed: Calibration?) = db.runInTransaction {
        dao.insert(sample)
        check(dao.progress(sample.recordingId, summary) == 1)
        if (changed != null) writeModel(changed)
    }

    fun save(model: Calibration) = db.runInTransaction { writeModel(model) }

    private fun writeModel(model: Calibration) {
        dao.saveBands(model.stats.mapIndexed { index, s ->
            Band(index, s.sensor, s.counter, s.mean, s.m2, s.duration, s.blocks)
        })
        dao.saveTaper(model.speed.mapIndexed { index, speed ->
            Taper(Calibration.edges[index], speed, model.seen[index])
        })
    }

    fun restore() = Calibration().also { model ->
        for (row in dao.bands()) with(model.stats[row.band]) {
            sensor = row.sensor; counter = row.counter; mean = row.mean
            m2 = row.m2; duration = row.duration; blocks = row.blocks
        }
        for (row in dao.taper()) {
            val index = Calibration.edges.indexOf(row.lower)
            model.speed[index] = row.speed
            model.seen[index] = row.seen
        }
    }
}
