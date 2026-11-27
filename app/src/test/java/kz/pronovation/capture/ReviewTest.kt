package kz.pronovation.capture

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kz.pronovation.capture.review.*
import kz.pronovation.capture.storage.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
class ReviewTest {
    @Test fun legacyHistoryMigratesAndReviewFollowsClipDeletion() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        val name = "old-history.db"
        app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE clips (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, created INTEGER NOT NULL, durationMs INTEGER NOT NULL, interrupted INTEGER NOT NULL, leftPeak INTEGER NOT NULL, rightPeak INTEGER NOT NULL)")
            db.execSQL("INSERT INTO clips VALUES ('old','Сохранённый звонок',10,2000,0,120,330)")
            db.version = 1
        }
        val db = Room.databaseBuilder(app, ClipDb::class.java, name).addMigrations(reviewMigration).build()
        try {
            assertEquals("Сохранённый звонок", db.clips().all().first().single().title)
            val row = Review("old", encodeLines(listOf(Line(1100, 1, "В пятницу"))), encodeFindings(listOf(Finding(1, "Просьба о доставке", 0))))
            db.reviews().save(row)
            val saved = db.reviews().get("old")!!
            assertEquals("В пятницу", decodeLines(saved.transcript).single().text)
            assertEquals(0, decodeFindings(saved.findings!!).single().source)
            db.clips().remove("old")
            assertNull(db.reviews().get("old"))
        } finally { db.close() }
    }

    @Test fun demoIsIdempotentAndContainsTwoDistinctSpeechTracks() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        app.recovery.await()
        val id = app.library.demo()
        assertEquals(id, app.library.demo())
        assertEquals(1, app.library.dao.ids().count { it == id })
        val starts = mutableListOf<Pair<Long, Int>>()
        var completed = 0
        speechWindows(app.library.file(id), { completed = it }) { ms, ch, data ->
            assertTrue(data.any { kotlin.math.abs(it) > 0.01f })
            starts += ms to ch
        }
        assertEquals(100, completed)
        assertEquals(setOf(0, 1), starts.map { it.second }.toSet())
        assertTrue(starts.filter { it.second == 0 }.minOf { it.first } < starts.filter { it.second == 1 }.minOf { it.first })
    }
    @Test fun escalationRequiresATangibleCustomerSignal() {
        assertTrue(explicitRisk(Line(0, 1, "Если снова перенесёте, я отменю заказ.")))
        assertFalse(explicitRisk(Line(0, 1, "Я не отменю заказ.")))
        assertFalse(explicitRisk(Line(0, 1, "Жалоб нет.")))
        assertFalse(explicitRisk(Line(0, 1, "Буду ждать звонка.")))
        assertFalse(explicitRisk(Line(0, 0, "Хотите оформить возврат денег?")))
    }
    @Test fun speechFormattingKeepsNegationAmountsAndUncertainWords() {
        assertEquals("Не отменю заказ №41 за 12,50 тенге!", readableSpeech("э-э-э,  не отменю заказ №41 за 12,50 тенге !"))
        assertEquals("На пятницу в 15:30.", readableSpeech("Напятницу в 15:30 ."))
        assertEquals("В субботу.", readableSpeech("В суботу."))
        assertEquals("Адрес [Неразборчиво], офис 8.", readableSpeech("адрес [неразборчиво], офис 8."))
        assertEquals(unclearSpeech, readableSpeech("[шум]"))
        assertEquals("Получить кресло в пятницу.", cardSentence(1, "Я хочу получить кресло в пятницу."))
        assertEquals("Я не хочу отменять заказ.", cardSentence(1, "Я не хочу отменять заказ."))
        assertFalse(explicitRisk(Line(0, 1, "Наш руководитель согласовал оплату.")))
        assertTrue(explicitRisk(Line(0, 1, "Соедините меня с руководителем.")))
    }

    @Test fun whisperKeepsAPhraseAcrossDiskReadsAndSkipsIsolatedClicks() {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        val wav = java.io.File.createTempFile("speech-windows", ".wav", app.cacheDir)
        try {
            WavSink(wav).apply {
                val voice = ByteArray(3840)
                for (at in voice.indices step 4) voice[at + 1] = 40
                val silence = ByteArray(3840)
                repeat(1320) { frame ->
                    append(if (frame == 20 || frame in 1185..1199 || frame in 1240..1260) voice else silence)
                }
                close()
            }
            WavSink.repair(wav)
            val starts = mutableListOf<Long>()
            speechWindows(wav, {}) { ms, channel, audio ->
                assertEquals(0, channel)
                assertTrue(audio.size >= 16000)
                starts += ms
            }
            assertEquals(1, starts.size)
            assertTrue(starts.single() in 23400..23700)
        } finally { wav.delete() }
    }

    @Test fun modelReadinessRequiresBothFiles() {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        val dir = java.io.File(app.cacheDir, "empty-models")
        assertFalse(Models(dir).ready())
        assertEquals(1307406223L, Model.entries.sumOf { it.size })
    }
}
