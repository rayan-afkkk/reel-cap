// JNI bridge between Kotlin (com.reelcap.app.smart.LlamaLib) and llama.cpp, used by Smart edit.
// One native handle per loaded model. Calls for a handle come from one Kotlin thread, except
// nativeAbort, which only flips an atomic that the generation loop checks between tokens.

#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <string>
#include <vector>
#include "llama.h"

#define TAG "EdioSmart"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

struct Handle {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    std::atomic<bool> abort{false};
};

Handle *handle(jlong ptr) { return reinterpret_cast<Handle *>(ptr); }

void quiet_log(ggml_log_level level, const char *text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR) LOGE("%s", text);
}

bool abort_cb(void *data) {
    auto *h = static_cast<Handle *>(data);
    return h != nullptr && h->abort.load();
}

std::string piece(const llama_vocab *vocab, llama_token t) {
    char buf[256];
    int n = llama_token_to_piece(vocab, t, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(-n, '\0');
        n = llama_token_to_piece(vocab, t, big.data(), (int) big.size(), 0, false);
        return n > 0 ? big.substr(0, n) : std::string();
    }
    return std::string(buf, n);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeLoad(JNIEnv *env, jobject, jstring modelPath, jint nCtx, jint nThreads) {
    llama_log_set(quiet_log, nullptr);
    llama_backend_init();
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(path, mp);
    env->ReleaseStringUTFChars(modelPath, path);
    if (model == nullptr) {
        LOGE("Failed to load model");
        return 0;
    }
    auto *h = new Handle();
    h->model = model;
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) nCtx;
    cp.n_batch = 512;
    cp.n_ubatch = 512;
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;
    cp.abort_callback = abort_cb;
    cp.abort_callback_data = h;
    h->ctx = llama_init_from_model(model, cp);
    if (h->ctx == nullptr) {
        LOGE("Failed to create context");
        llama_model_free(model);
        delete h;
        return 0;
    }
    return reinterpret_cast<jlong>(h);
}

JNIEXPORT void JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeFree(JNIEnv *, jobject, jlong ptr) {
    auto *h = handle(ptr);
    if (h == nullptr) return;
    if (h->ctx) llama_free(h->ctx);
    if (h->model) llama_model_free(h->model);
    delete h;
}

JNIEXPORT void JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeAbort(JNIEnv *, jobject, jlong ptr) {
    auto *h = handle(ptr);
    if (h != nullptr) h->abort.store(true);
}

/**
 * Runs [prompt] (already in the model's chat format) and returns the reply as UTF-8 bytes,
 * constrained by the GBNF [grammar]. [listener].onToken(count) is called after every token;
 * returning false from it stops early. Returns null on failure.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeGenerate(JNIEnv *env, jobject, jlong ptr, jstring jprompt, jstring jgrammar, jint maxTokens, jobject listener) {
    auto *h = handle(ptr);
    if (h == nullptr) return nullptr;
    h->abort.store(false);
    const llama_vocab *vocab = llama_model_get_vocab(h->model);

    const char *ps = env->GetStringUTFChars(jprompt, nullptr);
    std::string prompt(ps);
    env->ReleaseStringUTFChars(jprompt, ps);

    int n = -llama_tokenize(vocab, prompt.c_str(), (int) prompt.size(), nullptr, 0, true, true);
    std::vector<llama_token> tokens(n);
    if (llama_tokenize(vocab, prompt.c_str(), (int) prompt.size(), tokens.data(), n, true, true) < 0) {
        LOGE("Tokenize failed");
        return nullptr;
    }
    if ((uint32_t) n + (uint32_t) maxTokens > llama_n_ctx(h->ctx)) {
        LOGE("Prompt too long: %d tokens", n);
        return nullptr;
    }

    llama_memory_clear(llama_get_memory(h->ctx), true);

    jmethodID onToken = nullptr;
    if (listener != nullptr) {
        jclass cls = env->GetObjectClass(listener);
        onToken = env->GetMethodID(cls, "onToken", "(I)Z");
    }

    // Prompt in chunks of n_batch.
    const int batch = 512;
    for (int i = 0; i < n; i += batch) {
        int len = std::min(batch, n - i);
        if (llama_decode(h->ctx, llama_batch_get_one(tokens.data() + i, len)) != 0) {
            LOGE("Prompt decode failed");
            return nullptr;
        }
        if (h->abort.load()) return nullptr;
        if (onToken != nullptr) {
            // Negative counts report prompt progress (tokens read so far).
            jboolean go = env->CallBooleanMethod(listener, onToken, (jint) -(i + len));
            if (env->ExceptionCheck()) { env->ExceptionClear(); go = JNI_TRUE; }
            if (!go) return nullptr;
        }
    }

    const char *gs = env->GetStringUTFChars(jgrammar, nullptr);
    llama_sampler *chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler *grammar = llama_sampler_init_grammar(vocab, gs, "root");
    env->ReleaseStringUTFChars(jgrammar, gs);
    if (grammar == nullptr) {
        LOGE("Bad grammar");
        llama_sampler_free(chain);
        return nullptr;
    }
    llama_sampler_chain_add(chain, grammar);
    llama_sampler_chain_add(chain, llama_sampler_init_greedy());

    std::string out;
    for (int i = 0; i < maxTokens; i++) {
        llama_token t = llama_sampler_sample(chain, h->ctx, -1);
        if (llama_vocab_is_eog(vocab, t)) break;
        out += piece(vocab, t);
        if (llama_decode(h->ctx, llama_batch_get_one(&t, 1)) != 0) break;
        if (h->abort.load()) break;
        if (onToken != nullptr) {
            jboolean go = env->CallBooleanMethod(listener, onToken, (jint) (i + 1));
            if (env->ExceptionCheck()) { env->ExceptionClear(); go = JNI_TRUE; }
            if (!go) break;
        }
    }
    llama_sampler_free(chain);
    if (h->abort.load()) return nullptr;

    jbyteArray arr = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(arr, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return arr;
}

}  // extern "C"
