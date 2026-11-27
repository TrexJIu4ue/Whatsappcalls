package kz.pronovation.capture.review;

/** Both handles are confined to one review job. UTF-8 is passed explicitly across JNI. */
public final class Engines {
    static { System.loadLibrary("pn_whisper"); System.loadLibrary("pn_llama"); }
    private Engines() {}
    public static native long openSpeech(byte[] path);
    public static native byte[] transcribe(long model, float[] samples);
    public static native void closeSpeech(long model);
    public static native long openLanguage(byte[] path);
    public static native byte[] generate(long model, byte[] prompt, byte[] grammar);
    public static native void closeLanguage(long model);
}
