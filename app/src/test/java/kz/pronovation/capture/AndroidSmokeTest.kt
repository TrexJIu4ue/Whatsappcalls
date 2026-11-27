package kz.pronovation.capture

import android.os.Looper
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.wav.WavExtractor
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.DataSpec
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kz.pronovation.capture.ui.MainActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
class AndroidSmokeTest {
    @Test fun notificationAdvancesFromPortToCode() {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        val pairing = kz.pronovation.capture.adb.PairingNotice
        val manager = app.getSystemService(android.app.NotificationManager::class.java)
        fun action() = manager.activeNotifications.single { it.id == pairing.ID }.notification.actions.single()
        pairing.begin(app)
        fun replyPort(text: String) {
            val input = action().remoteInputs.single()
            val intent = android.content.Intent()
            android.app.RemoteInput.addResultsToIntent(arrayOf(input), intent, android.os.Bundle().apply {
                putCharSequence(input.resultKey, text)
            })
            kz.pronovation.capture.adb.PairingPortReceiver().onReceive(app, intent)
        }
        assertEquals("Ввести порт", action().title)
        replyPort("65536")
        assertEquals("Ввести порт", action().title)
        replyPort("37147")
        assertEquals("Ввести код", action().title)
        assertEquals(37147, shadowOf(action().actionIntent).savedIntent.getIntExtra(pairing.PORT, 0))
        assertEquals("002304", pairing.code("002304"))
        assertNull(pairing.code("12345"))
        assertNull(pairing.code("12345a"))
    }
    @Test fun dashboardActivityAttaches() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(c.get().window.decorView.isAttachedToWindow)
        assertTrue(c.get().window.decorView.hasWindowFocus() || c.get().window.decorView.isShown)
        c.pause().stop().destroy()
    }
    @Test fun callEndPublishesOnceAndDisconnectionKeepsOnlyConsentedFrames() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        app.recovery.await()
        val notes = mutableListOf<Phase>()
        val receiver = kz.pronovation.capture.monitor.RecordingInbox(app.library, { notes += it.phase }, {})
        suspend fun event(type: Char, id: Long) = receiver.frame(type, id, byteArrayOf())
        event('D', 1)
        assertTrue(runCatching { event('R', 1) }.isFailure)
        event('E', 1)
        assertTrue(app.library.dao.ids().isEmpty())
        event('D', 2)
        assertFalse(receiver.operator('Y', 1))
        assertTrue(runCatching { event('R', 2) }.isFailure)
        assertTrue(receiver.operator('Y', 2))
        assertFalse(receiver.operator('Y', 2))
        event('R', 2)
        receiver.frame('B', 2, ByteArray(3840) { 1 })
        event('E', 2)
        assertEquals(Phase.SAVED, notes.last())
        val complete = app.library.dao.all().first().single()
        assertFalse(complete.interrupted); assertEquals(20L, complete.durationMs)
        event('D', 3)
        assertTrue(receiver.operator('Y', 3))
        event('R', 3)
        receiver.frame('B', 3, ByteArray(3840) { 1 })
        assertTrue(receiver.operator('N',3))
        assertFalse(receiver.operator('Y',3))
        receiver.frame('B', 3, ByteArray(3840) { 2 })
        receiver.disconnected()
        val recovered = app.library.dao.all().first().single { it.interrupted }
        assertEquals(20L, recovered.durationMs)
    }
    @Test fun refusalAndInFlightStartNeverSaveAudio() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        app.recovery.await()
        val phases = mutableListOf<Phase>()
        val receiver = kz.pronovation.capture.monitor.RecordingInbox(app.library, { phases += it.phase }, {})
        suspend fun event(type: Char, id: Long) = receiver.frame(type, id, byteArrayOf())

        event('D', 11)
        assertFalse(receiver.operator('A', 11))
        assertTrue(receiver.operator('N', 11))
        assertFalse(receiver.operator('Y', 11))
        event('S', 11); event('E', 11)

        event('D', 12)
        assertTrue(receiver.operator('Y', 12))
        assertTrue(receiver.operator('N', 12))
        event('R', 12)
        receiver.frame('B', 12, ByteArray(3840) { 1 })
        event('S', 12); event('E', 12)
        assertFalse(Phase.RECORDING in phases)
        assertTrue(app.library.dao.ids().isEmpty())
    }
    @Test fun historyRecoversAndMedia3RecognizesStereoFile() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as CaptureApp
        app.recovery.await()
        val l = app.library
        val partial = l.open()
        partial.append(ByteArray(3840) { if (it % 4 == 0) 13 else 7 })
        partial.close()
        l.recover()
        val item = l.dao.all().first().single()
        assertTrue(item.interrupted); assertEquals(20,item.durationMs)
        l.recover(); assertEquals(1,l.dao.ids().size)
        l.dao.rename(item.id,"Test call")
        assertEquals("Test call",l.dao.all().first().single().title)
        val src = FileDataSource()
        val size = src.open(DataSpec(Uri.fromFile(l.file(item.id))))
        try { assertTrue(WavExtractor().sniff(DefaultExtractorInput(src,0,size))) } finally { src.close() }
        l.delete(item)
        assertTrue(l.dao.ids().isEmpty()); assertFalse(l.file(item.id).exists())
    }
}
