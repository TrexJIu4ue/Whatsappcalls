#include "bridge.hpp"
#include "llama.h"
#include <algorithm>
#include <mutex>

namespace {
using ModelPtr = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
using ContextPtr = std::unique_ptr<llama_context, decltype(&llama_free)>;
struct Session {
    ModelPtr model;
    ContextPtr ctx{nullptr, llama_free};
    std::vector<llama_token> previous;
    explicit Session(llama_model *m) : model(m, llama_model_free) {}
};
constexpr int response_budget = 96;
constexpr int batch_size = 512;
}

#define L(name) Java_kz_pronovation_capture_review_Engines_##name

extern "C" JNIEXPORT jlong JNICALL L(openLanguage)(JNIEnv *env, jclass, jbyteArray path) {
    static std::once_flag init;
    std::call_once(init, []{ llama_backend_init(); });
    auto params = llama_model_default_params();
    params.n_gpu_layers = 0;
    auto model = llama_model_load_from_file(bytes(env, path).c_str(), params);
    if (!model) { fail(env, "Qwen model load failed"); return 0; }
    return reinterpret_cast<jlong>(new Session(model));
}
extern "C" JNIEXPORT void JNICALL L(closeLanguage)(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}
extern "C" JNIEXPORT jbyteArray JNICALL L(generate)(JNIEnv *env, jclass, jlong handle, jbyteArray input, jbyteArray rules) {
    try {
        auto &session = *reinterpret_cast<Session *>(handle);
        auto model = session.model.get();
        auto vocab = llama_model_get_vocab(model);
        std::string prompt = bytes(env, input);
        std::vector<llama_token> tokens(prompt.size() + 8);
        int n = llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), tokens.size(), false, true);
        if (n <= 0 || n + response_budget > 4096) throw std::runtime_error("Transcript exceeds context window");
        tokens.resize(n);
        int prefix = 0;
        if (!session.ctx || llama_n_ctx(session.ctx.get()) < static_cast<unsigned>(n + response_budget)) {
            session.ctx.reset();
            auto params = llama_context_default_params();
            params.n_ctx = ((n + response_budget + 255) / 256) * 256;
            params.n_batch = batch_size;
            params.n_ubatch = 256;
            params.n_threads = params.n_threads_batch = 4;
            session.ctx.reset(llama_init_from_model(model, params));
            if (!session.ctx) throw std::runtime_error("Qwen context allocation failed");
        } else {
            // Keep the instructions shared by consecutive parts of this call. Always
            // evaluate at least the last token to obtain logits for the new answer.
            const int limit = std::min<int>(n - 1, session.previous.size());
            while (prefix < limit && session.previous[prefix] == tokens[prefix]) ++prefix;
            if (!llama_kv_self_seq_rm(session.ctx.get(), 0, prefix, -1)) {
                llama_kv_self_clear(session.ctx.get());
                prefix = 0;
            }
        }
        session.previous = tokens;
        auto ctx = session.ctx.get();
        auto chain = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        auto grammar = llama_sampler_init_grammar(vocab, bytes(env, rules).c_str(), "root");
        if (!grammar) throw std::runtime_error("Invalid card grammar");
        llama_sampler_chain_add(chain.get(), grammar);
        llama_sampler_chain_add(chain.get(), llama_sampler_init_greedy());
        for (int i = prefix; i < n; i += batch_size) {
            if (llama_decode(ctx, llama_batch_get_one(tokens.data()+i, std::min(batch_size, n-i))))
                throw std::runtime_error("Qwen prompt evaluation failed");
        }
        std::string result;
        for (int i = 0; i < response_budget; ++i) {
            auto token = llama_sampler_sample(chain.get(), ctx, -1);
            if (llama_vocab_is_eog(vocab, token)) return utf8(env, result);
            char piece[512];
            int size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
            if (size < 0) throw std::runtime_error("Qwen token decode failed");
            result.append(piece, size);
            if (llama_decode(ctx, llama_batch_get_one(&token, 1)))
                throw std::runtime_error("Qwen text generation failed");
        }
        throw std::runtime_error("Card generation reached its limit");
    } catch (const std::exception &error) { fail(env, error.what()); return nullptr; }
}
