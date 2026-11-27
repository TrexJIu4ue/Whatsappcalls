package com.jemcik.jemrec.shell;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.MediaCodec;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.genymobile.scrcpy.FakeContext;
import com.genymobile.scrcpy.Workarounds;
import com.genymobile.scrcpy.audio.AudioConfig;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.UUID;

/** One authenticated local ADB exec stream. No listening socket, files or automatic grants. */
public final class CallBridge {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final DataOutputStream output = new DataOutputStream(new FileOutputStream(FileDescriptor.out));
    private final ConsentGate gate = new ConsentGate();
    private final AudioManager audio;
    private final int uid;
    private final Voip.Policy policy;
    private volatile long ping = SystemClock.uptimeMillis();
    private volatile long streaming;
    private int audioSession = -1;
    private Voip.Capture capture;

    private CallBridge() throws Exception {
        Context c = FakeContext.get();
        uid = c.getPackageManager().getPackageUid("com.whatsapp", 0);
        audio = c.getSystemService(AudioManager.class);
        policy = Voip.Policy.register(uid);
    }
    public static void main(String[] args) {
        try {
            // JemRec Main prepares a main looper before scrcpy initializes ActivityThread.
            Looper.prepareMainLooper();
            Workarounds.apply();
            CallBridge bridge = new CallBridge();
            bridge.event('H', 0);
            new Thread(bridge::readCommands, "operator-input").start();
            new Thread(bridge::watchLease, "connection-lease").start();
            bridge.watch();
            Looper.loop();
        } catch (Throwable error) {
            android.util.Log.e("ProNovation", "Bridge stopped", error);
            try {
                String reason = error.getClass().getSimpleName() + ": " + error.getMessage();
                byte[] b = reason.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                DataOutputStream out = new DataOutputStream(new FileOutputStream(FileDescriptor.out));
                out.writeByte('X'); out.writeLong(0); out.writeInt(b.length); out.write(b); out.flush();
            } catch (Exception ignored) {}
        } finally { System.exit(1); }
    }
    private void watchLease() {
        while (SystemClock.uptimeMillis() - ping < 15000) SystemClock.sleep(1000);
        System.exit(0);
    }
    private void readCommands() {
        try {
            DataInputStream input = new DataInputStream(new FileInputStream(FileDescriptor.in));
            while (true) {
                int op = input.readUnsignedByte();
                long id = input.readLong();
                if (op == 'P') { ping = SystemClock.uptimeMillis(); main.post(() -> event('P', 0)); }
                else main.post(() -> command(op, id));
            }
        } catch (IOException ex) { System.exit(0); }
    }
    private synchronized void frame(int type, long id, byte[] data, int n) {
        if (type == 'B' && streaming != id) return;
        try {
            output.writeByte(type); output.writeLong(id); output.writeInt(n);
            if (n > 0) output.write(data, 0, n);
            output.flush();
        } catch (IOException e) { System.exit(0); }
    }
    private void event(int type, long id) { frame(type, id, null, 0); }

    private int activeSession() {
        if (audio.getMode() != AudioManager.MODE_IN_COMMUNICATION ||
            !Voip.callingUids(audio, false).contains(uid)) return -1;
        for (AudioRecordingConfiguration r : audio.getActiveRecordingConfigurations()) {
            if (Integer.valueOf(uid).equals(Voip.uidOf(r)))
                return r.getClientAudioSessionId();
        }
        return -1;
    }
    private final Runnable poll = this::tick;
    private void watch() {
        audio.addOnModeChangedListener(main::post, mode -> tick());
        audio.registerAudioRecordingCallback(new AudioManager.AudioRecordingCallback() {
            @Override public void onRecordingConfigChanged(java.util.List<AudioRecordingConfiguration> configs) { tick(); }
        }, main);
        audio.registerAudioPlaybackCallback(new AudioManager.AudioPlaybackCallback() {
            @Override public void onPlaybackConfigChanged(java.util.List<android.media.AudioPlaybackConfiguration> configs) { tick(); }
        }, main);
        tick();
    }
    private void tick() {
        main.removeCallbacks(poll);
        try {
            int session = activeSession();
            if (streaming != 0 && session == audioSession) {
                for (AudioRecordingConfiguration r : audio.getActiveRecordingConfigurations()) {
                    if (Integer.valueOf(uid).equals(Voip.uidOf(r)) && r.isClientSilenced()) {
                        long id = gate.id();
                        gate.finish(id);
                        stopCapture();
                        event('F', id);
                        break;
                    }
                }
            }
            if (session != audioSession) {
                if (gate.id() != 0) {
                    long old = gate.id();
                    stopCapture();
                    gate.end();
                    event('E', old);
                }
                audioSession = session;
                if (session >= 0) {
                    long id = (UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE) | 1;
                    gate.detect(id);
                    event('D', id);
                }
            }
        } catch (Throwable t) {
            event('F', gate.id());
            System.exit(1);
        }
        main.postDelayed(poll, gate.id() == 0 ? 1800 : 350);
    }
    private void command(int op, long id) {
        if (id == 0 || id != gate.id()) return;
        try {
            if (op == 'N' && gate.finish(id)) {
                stopCapture();
                event('S', id);
            } else if (op == 'Y' && activeSession() == audioSession && gate.confirmConsent(id)) {
                Voip.Capture source = new Voip.Capture(policy);
                capture = source;
                source.start();
                if (activeSession() != audioSession) throw new IOException("call changed");
                streaming = id;
                event('R', id);
                new Thread(() -> pump(id, source), "consented-pcm").start();
            }
        } catch (Throwable error) {
            gate.finish(id);
            stopCapture();
            event('F', id);
        }
    }
    private void stopCapture() {
        streaming = 0;
        if (capture != null) { capture.stop(); capture = null; }
    }
    private void pump(long id, Voip.Capture source) {
        ByteBuffer buf = ByteBuffer.allocate(AudioConfig.MAX_READ_SIZE);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (streaming == id) {
                buf.clear();
                int n = source.read(buf, info);
                if (n <= 0) throw new IOException("channel unavailable");
                frame('B', id, buf.array(), n);
            }
        } catch (Throwable ex) {
            main.post(() -> {
                if (streaming == id) {
                    gate.finish(id); stopCapture(); event('F', id);
                }
            });
        }
    }
}
