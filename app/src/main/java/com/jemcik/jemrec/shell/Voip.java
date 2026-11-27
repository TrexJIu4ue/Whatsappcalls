// Modified for ProNovation: WhatsApp UID filter, consent-scoped capture, fail on channel loss.
package com.jemcik.jemrec.shell;

import com.genymobile.scrcpy.FakeContext;
import com.genymobile.scrcpy.audio.AudioCapture;
import com.genymobile.scrcpy.audio.AudioCaptureException;
import com.genymobile.scrcpy.audio.AudioConfig;
import com.genymobile.scrcpy.util.Ln;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaCodec;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Set;

/**
 * WhatsApp-only adaptation of JemRec 1.3's VoIP capture. The audio policy can
 * be armed while idle; only CallBridge opens its sink and the local microphone
 * after the operator has confirmed the announcement and an affirmative reply.
 * The shell must already have Android's voice-output capture privilege. Android
 * can reject the mix or silence an input. There is no fallback audio source.
 */
final class Voip {

    private static final int SAMPLE_RATE = AudioConfig.SAMPLE_RATE;

    static final class Policy {
        private final Object policy;
        private final Object mix;
        private final Class<?> policyClass;
        private final Class<?> mixClass;

        private Policy(Object policy, Object mix, Class<?> policyClass, Class<?> mixClass) {
            this.policy = policy;
            this.mix = mix;
            this.policyClass = policyClass;
            this.mixClass = mixClass;
        }

        @SuppressLint("PrivateApi")
        static Policy register(int whatsappUid) throws Exception {
            Class<?> ruleClass = Class.forName("android.media.audiopolicy.AudioMixingRule");
            Class<?> ruleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
            Object ruleBuilder = ruleBuilderClass.getConstructor().newInstance();
            // Android 13 and later only; before it, the role follows from the
            // first rule - a usage rule makes a mix of players, which is what
            // this is. On Android 12 asking for the method threw before Android
            // was even asked.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ruleBuilderClass.getMethod("setTargetMixRole", int.class)
                        .invoke(ruleBuilder, ruleClass.getField("MIX_ROLE_PLAYERS").getInt(null));
            }
            AudioAttributes voice = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build();
            ruleBuilderClass.getMethod("addMixRule", int.class, Object.class)
                    .invoke(ruleBuilder, ruleClass.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null), voice);
            ruleBuilderClass.getMethod("voiceCommunicationCaptureAllowed", boolean.class).invoke(ruleBuilder, true);
            ruleBuilderClass.getMethod("addMixRule", int.class, Object.class)
                    .invoke(ruleBuilder, ruleClass.getField("RULE_MATCH_UID").getInt(null), whatsappUid);
            Object rule = ruleBuilderClass.getMethod("build").invoke(ruleBuilder);

            Class<?> mixClass = Class.forName("android.media.audiopolicy.AudioMix");
            Class<?> mixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix$Builder");
            Object mixBuilder = mixBuilderClass.getConstructor(ruleClass).newInstance(rule);
            mixBuilderClass.getMethod("setFormat", AudioFormat.class).invoke(mixBuilder, AudioConfig.createAudioFormat());
            mixBuilderClass.getMethod("setRouteFlags", int.class)
                    .invoke(mixBuilder, mixClass.getField("ROUTE_FLAG_LOOP_BACK_RENDER").getInt(null));
            Object mix = mixBuilderClass.getMethod("build").invoke(mixBuilder);

            Class<?> policyClass = Class.forName("android.media.audiopolicy.AudioPolicy");
            Class<?> policyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");
            Object policyBuilder = policyBuilderClass.getConstructor(Context.class).newInstance(FakeContext.get());
            policyBuilderClass.getMethod("addMix", mixClass).invoke(policyBuilder, mix);
            Object policy = policyBuilderClass.getMethod("build").invoke(policyBuilder);

            Method register = AudioManager.class.getDeclaredMethod("registerAudioPolicyStatic", policyClass);
            register.setAccessible(true);
            int result = (int) register.invoke(null, policy);
            if (result != 0) {
                // Android's reason is in its own log (AudioService). Where the
                // shell lacks CAPTURE_VOICE_COMMUNICATION_OUTPUT - stock Android
                // before 14 - this is always the answer; the app checks for that
                // permission first (VoipApps.supported) and does not ask.
                throw new IllegalStateException("registerAudioPolicyStatic returned " + result
                        + " - Android refused to let the shell copy call audio");
            }
            Ln.i("voip: audio policy registered, copying voice-call playback");
            return new Policy(policy, mix, policyClass, mixClass);
        }

        AudioRecord sink() throws Exception {
            return (AudioRecord) policyClass.getMethod("createAudioRecordSink", mixClass).invoke(policy, mix);
        }

        void unregister() {
            try {
                Method m = AudioManager.class.getDeclaredMethod("unregisterAudioPolicyAsyncStatic", policyClass);
                m.setAccessible(true);
                m.invoke(null, policy);
                Ln.i("voip: audio policy unregistered");
            } catch (Throwable t) {
                Ln.w("voip: could not unregister the audio policy: " + t);
            }
        }
    }

    static Set<Integer> callingUids(AudioManager audio, boolean withThisProcess) {
        Set<Integer> playing = new HashSet<>();
        for (AudioPlaybackConfiguration p : audio.getActivePlaybackConfigurations()) {
            if (p.getAudioAttributes().getUsage() == AudioAttributes.USAGE_VOICE_COMMUNICATION) {
                Integer uid = uidOf(p);
                if (uid != null) {
                    playing.add(uid);
                }
            }
        }
        Set<Integer> calling = new HashSet<>();
        for (AudioRecordingConfiguration r : audio.getActiveRecordingConfigurations()) {
            Integer uid = uidOf(r);
            if (uid != null && (withThisProcess || uid != android.os.Process.myUid()) && playing.contains(uid)) {
                calling.add(uid);
            }
        }
        return calling;
    }

    static @Nullable Integer uidOf(Object config) {
        try {
            return (Integer) config.getClass().getMethod("getClientUid").invoke(config);
        } catch (Throwable t) {
            return null;
        }
    }

    // --- the capture -----------------------------------------------------------------

    /**
     * Both sides as one stereo stream: the user on the left, the other person
     * on the right (Stereo.write says why).
     *
     * The microphone is the clock. Each read takes the next block of it and
     * whatever the copy of the call has delivered: silence where the copy is
     * short (the app paused its player, a route change), and the oldest of it
     * dropped if it ever runs too far ahead, so two clocks that drift apart
     * over a long call cannot pull the sides out of step by more than that.
     * Without a microphone - dropped by the guard, or never started - a timer
     * paces the reads instead, so the encoder never stalls.
     */
    static final class Capture implements AudioCapture {
        private static final int FRAMES = 960;              // 20 ms
        private static final int MAX_AHEAD = SAMPLE_RATE / 5; // 200 ms

        /** Reads between two looks for the phone call's own microphone
         *  silenced: about a second (phoneGuard). */
        private static final int GUARD_READS = 50;

        private final Policy policy;
        private int reads;
        private @Nullable AudioRecord far;
        private volatile @Nullable AudioRecord near;
        private @Nullable Pump farPump;
        /** Volatile: the guard's thread closes it, the reader opens it again. */
        private volatile @Nullable Pump nearPump;
        private volatile boolean running;
        private long framesOut;
        private long startUs;
        /** One read's worth of each side, reused: fifty reads a second. */
        private final short[] mine = new short[FRAMES];
        private final short[] theirs = new short[FRAMES * 2];

        Capture(Policy policy) { this.policy = policy; }

        boolean hasMic() {
            return near != null;
        }

        @Override
        public void checkCompatibility() throws AudioCaptureException {
            if (policy == null) {
                throw new AudioCaptureException();
            }
        }

        @Override
        public void start() throws AudioCaptureException {
            try {
                far = policy.sink();
                far.startRecording();
            } catch (Throwable t) {
                Ln.e("voip: could not read the call's audio", t);
                throw new AudioCaptureException();
            }
            farPump = new Pump("far", far, 2);
            farPump.start();
            try {
                near = mic();
                near.startRecording();
                nearPump = new Pump("near", near, 1);
                nearPump.start();
            } catch (Throwable t) {
                Ln.w("local microphone unavailable", t);
                throw new AudioCaptureException();
            }
            running = true;
            // The monotonic clock, as every other capture stamps with
            // (AudioRecordReader, AudioEncoder.fixTimestamp) and the app
            // places packets by (PacketClock): elapsedRealtime, which this
            // used, runs on through the phone's sleep, and would put the
            // first packet of a phone call recorded here that far past its
            // place - found reading the code (2026-10-24), not seen.
            startUs = System.nanoTime() / 1000;

            Ln.i("voip: recording both sides (" + (near != null ? "mic on" : "mic off") + ")");
        }

        @SuppressLint({"WrongConstant", "MissingPermission"})
        private static AudioRecord mic() {
            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build();
            return new AudioRecord.Builder()
                    .setContext(FakeContext.get())
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(format)
                    .setPrivacySensitive(false)
                    .setBufferSizeInBytes(8 * AudioRecord.getMinBufferSize(
                            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))
                    .build();
        }

        boolean silenced() {
            AudioRecord mic = near;
            if (mic == null) return true;
            AudioRecordingConfiguration config = mic.getActiveRecordingConfiguration();
            return config != null && config.isClientSilenced();
        }

        /** The microphone let go: by the guard, or as this stops - which is
         *  not the guard's drop, and leaves [micDropped] as it was. */
        private void closeMic() {
            AudioRecord mic = near;
            near = null;
            if (nearPump != null) nearPump.close();
            else if (mic != null) mic.release();
        }

        @Override
        public int read(ByteBuffer out, MediaCodec.BufferInfo info) {
            if (!running) {
                return -1;
            }
            Pump np = nearPump;
            boolean fromMic = near != null && np != null && np.take(mine, FRAMES, true);
            if (!running) {
                return -1;
            }
            if (!fromMic) {
                // No microphone - never started, dropped by the guard while
                // this read waited on it, or failed (below). The call goes on
                // with the other side only, paced by the clock.
                java.util.Arrays.fill(mine, (short) 0);
                long due = startUs + (framesOut + FRAMES) * 1_000_000L / SAMPLE_RATE;
                long wait = due - System.nanoTime() / 1000;
                if (wait > 0) {
                    SystemClock.sleep(wait / 1000 + 1);
                }
            }
            Pump fp = farPump;
            if (fp == null) {
                return -1; // start() sets it before running, or throws
            }
            // The other side's record failed - the audio server gone, say:
            // its error, so the recording's capture is made anew
            // (Restarting). Until 1.2's reviews it was read as silence, and
            // the rest of a messenger call, or of a phone call through the
            // mixer, would have been recorded silent with nothing said (read
            // from the code, 2026-11-18; not produced).
            if (fp.failed != 0) {
                return fp.failed;
            }
            // The microphone's failed: let go, said, and the other side goes
            // on - failed as a read, a microphone that would not come back
            // ended the whole recording once the restarts ran out, the call's
            // side with it. Not the guard's drop, which is the call's for the
            // rest of it (micDropped): a capture made anew later opens the
            // microphone again (reviews, 2026-11-18). The guard's own drop
            // closes the pump, whose read then stops unsaid (Pump.run).
            if (np != null && np.failed != 0 && near != null) {
                return np.failed;
            }
            fp.dropBeyond(MAX_AHEAD * 2);
            fp.take(theirs, FRAMES * 2, false);
            Stereo.write(mine, theirs, FRAMES, out);
            int bytes = FRAMES * AudioConfig.CHANNELS * AudioConfig.BYTES_PER_SAMPLE;
            long pts = startUs + framesOut * 1_000_000L / SAMPLE_RATE;
            framesOut += FRAMES;
            info.set(0, bytes, pts, 0);
            if (++reads % GUARD_READS == 0 && silenced()) return -1;
            return bytes;
        }

        @Override
        public void stop() {
            running = false;
            closeMic();
            if (farPump != null) farPump.close();
            else if (far != null) far.release();
        }
    }

    /**
     * One AudioRecord drained on its own thread into a bounded queue of
     * samples, so neither side's reads ever wait on the other's.
     */
    static final class Pump implements Runnable {
        private final String name;
        private final AudioRecord record;
        private final Thread thread;
        private final short[] ring;
        private int head;
        private int size;
        private volatile boolean running = true;

        /** The read error this side stopped on, or 0: the capture says it,
         *  rather than going on with silence for it (Capture.read). */
        volatile int failed;

        Pump(String name, AudioRecord record, int channels) {
            this.name = name;
            this.record = record;
            this.ring = new short[SAMPLE_RATE * channels * 2]; // two seconds
            this.thread = new Thread(this, "jemrec-voip-" + name);
        }

        void start() {
            thread.start();
        }

        void halt() {
            running = false;
            synchronized (this) {
                notifyAll();
            }
        }

        /**
         * In this order: stop reading, stop the record (which wakes a read
         * blocked in it), wait for the thread to leave read(), and only then
         * release. Releasing an AudioRecord another thread is still reading
         * frees it under that read.
         */
        void close() {
            halt();
            try {
                record.stop();
            } catch (Throwable ignored) {
                // already stopped
            }
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (thread.isAlive()) {
                Ln.w("voip: " + name + " reader did not stop; leaving the record unreleased");
                return;
            }
            record.release();
        }

        @Override
        public void run() {
            short[] buf = new short[SAMPLE_RATE / 50 * 2];
            while (running) {
                int n = record.read(buf, 0, buf.length);
                if (n < 0) {
                    Ln.w("voip: " + name + " read error " + n);
                    // An error of the record's own, not one from close()
                    // stopping it under this read: only that one is said.
                    if (running) {
                        failed = n;
                    }
                    break;
                }
                if (n > 0) {
                    put(buf, n);
                }
            }
            // However it ended, say so: a read waiting on this side must not
            // wait for samples that will never come.
            halt();
        }

        private synchronized void put(short[] src, int n) {
            for (int i = 0; i < n; i++) {
                if (size == ring.length) {
                    // Full: the oldest goes, nothing blocks the reader.
                    head = (head + 1) % ring.length;
                    size--;
                }
                ring[(head + size) % ring.length] = src[i];
                size++;
            }
            notifyAll();
        }

        /** Fill dst with n samples. Waiting for them if [wait]; otherwise what
         *  there is, and silence for the rest. False if it stopped first. */
        synchronized boolean take(short[] dst, int n, boolean wait) {
            if (wait) {
                while (size < n && running) {
                    try {
                        wait(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
                if (size < n) {
                    return false;
                }
            }
            int got = Math.min(n, size);
            for (int i = 0; i < got; i++) {
                dst[i] = ring[head];
                head = (head + 1) % ring.length;
            }
            size -= got;
            for (int i = got; i < n; i++) {
                dst[i] = 0;
            }
            return true;
        }

        /** Keep at most [max] samples waiting: the rest is the past. */
        synchronized void dropBeyond(int max) {
            if (size > max) {
                int drop = size - max;
                head = (head + drop) % ring.length;
                size = max;
            }
        }
    }
}
