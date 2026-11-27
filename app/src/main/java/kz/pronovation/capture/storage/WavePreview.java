package kz.pronovation.capture.storage;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Samples the fixed 44-byte-header PCM16 stereo format written by WavSink. */
public final class WavePreview {
    private WavePreview() {}

    public static float[] read(File file) throws IOException {
        float[] levels = new float[48];
        try (RandomAccessFile wav = new RandomAccessFile(file, "r")) {
            long frames = Math.max(0, wav.length() - 44) / 4;
            byte[] buffer = new byte[512 * 4];
            for (int i = 0; i < levels.length; i++) {
                long first = frames * i / levels.length;
                long end = frames * (i + 1) / levels.length;
                int count = (int) Math.min(buffer.length / 4, end - first);
                if (count == 0) continue;
                long centerWindow = first + (end - first - count) / 2;
                wav.seek(44 + centerWindow * 4);
                wav.readFully(buffer, 0, count * 4);
                int peak = 0;
                for (int b = 0; b < count * 4; b += 2) {
                    short value = (short) ((buffer[b] & 255) | (buffer[b + 1] << 8));
                    peak = Math.max(peak, Math.abs((int) value));
                }
                levels[i] = (float) Math.sqrt(peak / 32768.0);
            }
        }
        return levels;
    }
}
