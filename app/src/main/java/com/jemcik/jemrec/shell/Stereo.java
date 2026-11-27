package com.jemcik.jemrec.shell;
// Adapted from JemRec Checks.stereo (Apache-2.0).
final class Stereo {
    static void write(short[] mine, short[] theirs, int frames, java.nio.ByteBuffer out) {
        out.order(java.nio.ByteOrder.nativeOrder());
        for (int i = 0; i < frames; i++) {
            out.putShort(mine[i]);
            out.putShort((short) ((theirs[2 * i] + theirs[2 * i + 1]) / 2));
        }
    }
}
