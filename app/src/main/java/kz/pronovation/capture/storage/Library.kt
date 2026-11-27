package kz.pronovation.capture.storage

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

@Entity(tableName = "clips")
data class Clip(@PrimaryKey val id: String, val title: String, val created: Long,
                val durationMs: Long, val interrupted: Boolean, val leftPeak: Int, val rightPeak: Int)
@Dao
interface Clips {
    @Query("SELECT * FROM clips ORDER BY created DESC") fun all(): Flow<List<Clip>>
    @Query("SELECT id FROM clips") suspend fun ids(): List<String>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(clip: Clip)
    @Query("UPDATE clips SET title = :title WHERE id = :id") suspend fun rename(id: String, title: String)
    @Query("DELETE FROM clips WHERE id = :id") suspend fun remove(id: String)
}
@Entity(tableName = "reviews", foreignKeys = [ForeignKey(entity = Clip::class,
    parentColumns = ["id"], childColumns = ["clipId"], onDelete = ForeignKey.CASCADE)])
data class Review(@PrimaryKey val clipId: String, val transcript: String, val findings: String?)

@Dao
interface Reviews {
    @Query("SELECT * FROM reviews WHERE clipId = :id") fun watch(id: String): Flow<Review?>
    @Query("SELECT * FROM reviews WHERE clipId = :id") suspend fun get(id: String): Review?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(review: Review)
}

val reviewMigration = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS reviews (clipId TEXT NOT NULL PRIMARY KEY, transcript TEXT NOT NULL, findings TEXT, FOREIGN KEY(clipId) REFERENCES clips(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
    }
}

@Database(entities = [Clip::class, Review::class], version = 2)
abstract class ClipDb : RoomDatabase() { abstract fun clips(): Clips; abstract fun reviews(): Reviews }

/** Standard 48 kHz stereo PCM WAV. Header can be reconstructed after process death. */
class WavSink(val part: File) {
    private val out = RandomAccessFile(part, "rw")
    var leftPeak = 0
    var rightPeak = 0
    init { out.setLength(0); out.write(ByteArray(44)) }
    fun append(bytes: ByteArray) {
        require(bytes.size % 4 == 0)
        check(out.length() + bytes.size < 4_294_967_000L) { "Достигнут предел размера WAV" }
        out.write(bytes)
        val pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        while (pcm.hasRemaining()) {
            leftPeak = maxOf(leftPeak, kotlin.math.abs(pcm.short.toInt()))
            rightPeak = maxOf(rightPeak, kotlin.math.abs(pcm.short.toInt()))
        }
    }
    fun close() = out.close()
    companion object {
        fun repair(file: File): Long {
            RandomAccessFile(file, "rw").use { f ->
                val data = ((f.length() - 44).coerceAtLeast(0) / 4) * 4
                if (data == 0L) return 0
                f.setLength(data + 44)
                val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                b.put("RIFF".toByteArray()).putInt((36 + data).toInt()).put("WAVEfmt ".toByteArray())
                    .putInt(16).putShort(1).putShort(2).putInt(48000).putInt(192000)
                    .putShort(4).putShort(16).put("data".toByteArray()).putInt(data.toInt())
                f.seek(0); f.write(b.array()); f.fd.sync()
                return data
            }
        }
    }
}
class Library(private val ctx: Context) {
    private val folder = File(ctx.filesDir, "recordings").apply { mkdirs() }
    private val db = Room.databaseBuilder(ctx, ClipDb::class.java, "history.db").addMigrations(reviewMigration).build()
    val dao = db.clips()
    val reviews = db.reviews()
    fun file(id: String) = File(folder, "$id.wav")
    private val demoLock = kotlinx.coroutines.sync.Mutex()
    suspend fun demo(): String {
        demoLock.lock()
        try {
            val id = "1700000000000_demo"
            val output = file(id)
            if (!output.exists()) {
                val tmp = File(folder, "delivery.import")
                java.util.zip.GZIPInputStream(ctx.assets.open("demo/delivery.dat")).use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
                check(tmp.renameTo(output))
            }
            dao.add(Clip(id, "Демозвонок · Доставка кресла", 1700000000000L,
                (output.length() - 44) / 192, false, -1, -1))
            return id
        } finally { demoLock.unlock() }
    }
    fun open(): WavSink {
        check(folder.usableSpace > 8_000_000) { "Недостаточно места для записи" }
        return WavSink(File(folder, "${System.currentTimeMillis()}_${UUID.randomUUID()}.part"))
    }
    suspend fun finish(sink: WavSink, interrupted: Boolean): Clip? {
        sink.close()
        return publish(sink.part, interrupted, sink.leftPeak, sink.rightPeak)
    }
    private suspend fun publish(source: File, interrupted: Boolean, left: Int, right: Int): Clip? {
        val bytes = WavSink.repair(source)
        if (bytes == 0L) { check(source.delete()); return null }
        val id = source.nameWithoutExtension
        if (source != file(id)) check(source.renameTo(file(id))) { "Не удалось сохранить WAV" }
        val at = id.substringBefore('_').toLong()
        val label = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(at))
        val clip = Clip(id, "WhatsApp · $label", at, bytes / 192, interrupted, left, right)
        dao.add(clip)
        return clip
    }
    suspend fun recover() {
        val known = dao.ids().toSet()
        for (f in folder.listFiles().orEmpty()) {
            if (f.extension == "part" || (f.extension == "wav" && f.nameWithoutExtension !in known))
                publish(f, true, -1, -1)
        }
        for (id in known) if (!file(id).exists()) dao.remove(id)
    }
    suspend fun delete(clip: Clip) {
        val wav = file(clip.id)
        check(!wav.exists() || wav.delete()) { "Не удалось удалить файл" }
        dao.remove(clip.id)
    }
}
