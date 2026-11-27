#include "bridge.hpp"
#include "whisper.h"
#include <algorithm>
#include <cmath>
#include <cctype>

#define W(name) Java_kz_pronovation_capture_review_Engines_##name

extern "C" JNIEXPORT jlong JNICALL W(openSpeech)(JNIEnv *env, jclass, jbyteArray path) {
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    auto ctx = whisper_init_from_file_with_params(bytes(env, path).c_str(), params);
    if (!ctx) fail(env, "Whisper model load failed");
    return reinterpret_cast<jlong>(ctx);
}
extern "C" JNIEXPORT void JNICALL W(closeSpeech)(JNIEnv *, jclass, jlong handle) {
    whisper_free(reinterpret_cast<whisper_context *>(handle));
}
// Whisper tokens can contain fragments of a UTF-8 character. Reassemble the word
// before marking it uncertain, and retain its original text in the audio recording.
static std::string segment_text(whisper_context *ctx, int segment) {
    std::string result, word;
    float log_sum = 0.0f;
    float lowest = 1.0f;
    int count = 0;
    auto flush = [&]() {
        if (word.empty()) return;
        const bool uncertain = count > 0 && lowest < .10f && log_sum < count * std::log(.40f);
        result += uncertain ? "[неразборчиво]" : word;
        word.clear();
        log_sum = 0.0f;
        lowest = 1.0f;
        count = 0;
    };
    for (int j = 0; j < whisper_full_n_tokens(ctx, segment); ++j) {
        const auto token = whisper_full_get_token_data(ctx, segment, j);
        if (token.id >= whisper_token_eot(ctx)) continue;
        const std::string piece = whisper_full_get_token_text(ctx, segment, j);
        bool scored = false;
        for (unsigned char c : piece) {
            if (std::isspace(c)) {
                flush();
                result += ' ';
                scored = false;
            } else {
                word += static_cast<char>(c);
                if (!scored && (c >= 128 || std::isalnum(c))) {
                    log_sum += std::log(std::max(.00001f, token.p));
                    lowest = std::min(lowest, token.p);
                    ++count;
                    scored = true;
                }
            }
        }
    }
    flush();
    return result;
}
extern "C" JNIEXPORT jbyteArray JNICALL W(transcribe)(JNIEnv *env, jclass, jlong handle, jfloatArray audio) {
    try {
        auto ctx = reinterpret_cast<whisper_context *>(handle);
        int n = env->GetArrayLength(audio);
        std::vector<float> pcm(n);
        env->GetFloatArrayRegion(audio, 0, n, pcm.data());
        auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        params.language = "ru";
        params.n_threads = 4;
        params.no_context = true;
        // One encoder position covers 320 input samples. Leave acoustic context
        // beyond the last sample and keep at least 14 seconds for short phrases.
        const int positions = (n + 319) / 320 + 128;
        params.audio_ctx = std::min(whisper_n_audio_ctx(ctx), std::max(704, ((positions + 63) / 64) * 64));
        params.print_progress = params.print_timestamps = params.print_realtime = false;
        params.suppress_blank = params.suppress_nst = true;
        params.temperature_inc = 0;
        if (whisper_full(ctx, params, pcm.data(), n) != 0) throw std::runtime_error("Whisper inference failed");
        std::string out;
        for (int i = 0; i < whisper_full_n_segments(ctx); ++i) {
            if (whisper_full_get_segment_no_speech_prob(ctx, i) > 0.65f) continue;
            auto text = segment_text(ctx, i);
            for (char &c : text) if (c == '\n' || c == '\t' || c == '\r') c = ' ';
            out += std::to_string(10 * whisper_full_get_segment_t0(ctx, i)) + "\t" + text + "\n";
        }
        return utf8(env, out);
    } catch (const std::exception &error) { fail(env, error.what()); return nullptr; }
}
