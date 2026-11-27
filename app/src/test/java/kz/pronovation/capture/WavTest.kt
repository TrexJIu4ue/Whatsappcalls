package kz.pronovation.capture

import kz.pronovation.capture.storage.WavSink
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class WavTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun stereoContainerAndPeaks() {
        val f = folder.newFile()
        val sink = WavSink(f)
        sink.append(byteArrayOf(1,0,-3,-1,0,-128,0,64))
        sink.close()
        assertEquals(32768,sink.leftPeak); assertEquals(16384,sink.rightPeak)
        assertEquals(8L,WavSink.repair(f))
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(b.array(),0,4)); assertEquals("WAVE",String(b.array(),8,4))
        assertEquals(2,b.getShort(22).toInt()); assertEquals(48000,b.getInt(24))
        assertEquals(16,b.getShort(34).toInt()); assertEquals(8,b.getInt(40))
        assertEquals(-32768,b.getShort(48).toInt())
    }
    @Test fun interruptedTailTrimsOnlyIncompleteFrame() {
        val f = folder.newFile(); f.writeBytes(ByteArray(44+3840+2))
        assertEquals(3840L,WavSink.repair(f)); assertEquals(3884L,f.length())
        assertEquals(3840L,WavSink.repair(f))
    }
    @Test fun emptyStagingFileIsUnpublishable() {
        val f = folder.newFile(); WavSink(f).close(); assertEquals(0L,WavSink.repair(f))
    }
}
