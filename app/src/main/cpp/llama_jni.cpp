// JNI bridge between Kotlin (com.reelcap.app.smart.LlamaLib) and llama.cpp, used by Smart edit.
// One native handle per loaded model. Calls for a handle come from one Kotlin thread, except
// nativeAbort, which only flips an atomic that the generation loop checks between tokens.

#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <cmath>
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
    /** Every token in the context's memory, in order, so it can be saved and trimmed. */
    std::vector<llama_token> past;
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
Java_com_reelcap_app_smart_LlamaLib_nativeLoad(JNIEnv *env, jobject, jstring modelPath, jint nCtx, jint nThreads, jboolean compactMemory) {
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
    if (compactMemory) {
        // 8-bit memory: about half the RAM and half the saved file, for long chats.
        cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
        cp.type_k = GGML_TYPE_Q8_0;
        cp.type_v = GGML_TYPE_Q8_0;
    }
    h->ctx = llama_init_from_model(model, cp);
    if (h->ctx == nullptr && compactMemory) {
        LOGE("8-bit memory unavailable, using the default");
        cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
        cp.type_k = GGML_TYPE_F16;
        cp.type_v = GGML_TYPE_F16;
        h->ctx = llama_init_from_model(model, cp);
    }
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

}  // extern "C"

namespace {

jmethodID token_method(JNIEnv *env, jobject listener) {
    if (listener == nullptr) return nullptr;
    jclass cls = env->GetObjectClass(listener);
    return env->GetMethodID(cls, "onToken", "(I)Z");
}

bool report(JNIEnv *env, jobject listener, jmethodID onToken, int value) {
    if (onToken == nullptr) return true;
    jboolean go = env->CallBooleanMethod(listener, onToken, (jint) value);
    if (env->ExceptionCheck()) { env->ExceptionClear(); go = JNI_TRUE; }
    return go;
}

/** Tokenizes [text]; [first] adds the beginning-of-text token. Empty on failure. */
std::vector<llama_token> tokenize(JNIEnv *env, Handle *h, jstring jtext, bool first) {
    const llama_vocab *vocab = llama_model_get_vocab(h->model);
    const char *ps = env->GetStringUTFChars(jtext, nullptr);
    std::string text(ps);
    env->ReleaseStringUTFChars(jtext, ps);
    if (text.empty()) return {};
    int n = -llama_tokenize(vocab, text.c_str(), (int) text.size(), nullptr, 0, first, true);
    std::vector<llama_token> tokens(n);
    if (n <= 0 || llama_tokenize(vocab, text.c_str(), (int) text.size(), tokens.data(), n, first, true) < 0) {
        LOGE("Tokenize failed");
        return {};
    }
    return tokens;
}

/** Reads [tokens] into memory after what is there, in chunks, reporting -(tokens read). */
bool read_tokens(JNIEnv *env, Handle *h, const std::vector<llama_token> &tokens, jobject listener, jmethodID onToken) {
    const int batch = 512;
    const int n = (int) tokens.size();
    for (int i = 0; i < n; i += batch) {
        int len = std::min(batch, n - i);
        if (llama_decode(h->ctx, llama_batch_get_one(const_cast<llama_token *>(tokens.data()) + i, len)) != 0) {
            LOGE("Prompt decode failed");
            return false;
        }
        h->past.insert(h->past.end(), tokens.begin() + i, tokens.begin() + i + len);
        if (h->abort.load()) return false;
        // Negative counts report prompt progress (tokens read so far).
        if (!report(env, listener, onToken, -(i + len))) return false;
    }
    return true;
}

/** Writes up to [maxTokens] under [jgrammar] after what is in memory. Null when stopped or failed. */
jbyteArray write_reply(JNIEnv *env, Handle *h, jstring jgrammar, int maxTokens, jobject listener, jmethodID onToken) {
    const llama_vocab *vocab = llama_model_get_vocab(h->model);
    const char *gs = env->GetStringUTFChars(jgrammar, nullptr);
    llama_sampler *grammar = llama_sampler_init_grammar(vocab, gs, "root");
    env->ReleaseStringUTFChars(jgrammar, gs);
    if (grammar == nullptr) {
        LOGE("Bad grammar");
        return nullptr;
    }

    // Greedy, held to the grammar. Checking the grammar against the whole vocabulary on every token
    // is the slow part on a phone, so the model's top pick is checked alone first; only when the
    // grammar rejects it is the whole vocabulary filtered (the same shortcut llama.cpp's own tools take).
    const int n_vocab = llama_vocab_n_tokens(vocab);
    std::vector<llama_token_data> all(n_vocab);
    std::string out;
    for (int i = 0; i < maxTokens; i++) {
        const float *logits = llama_get_logits_ith(h->ctx, -1);
        if (logits == nullptr) break;
        llama_token t = 0;
        for (llama_token j = 1; j < n_vocab; j++) if (logits[j] > logits[t]) t = j;
        llama_token_data one = {t, logits[t], 0.0f};
        llama_token_data_array single = {&one, 1, -1, false};
        llama_sampler_apply(grammar, &single);
        if (std::isinf(single.data[0].logit) && single.data[0].logit < 0) {
            for (llama_token j = 0; j < n_vocab; j++) all[j] = {j, logits[j], 0.0f};
            llama_token_data_array cur = {all.data(), (size_t) n_vocab, -1, false};
            llama_sampler_apply(grammar, &cur);
            int best = -1;
            for (size_t j = 0; j < cur.size; j++) {
                if (std::isinf(cur.data[j].logit) && cur.data[j].logit < 0) continue;
                if (best < 0 || cur.data[j].logit > cur.data[best].logit) best = (int) j;
            }
            if (best < 0) break;
            t = cur.data[best].id;
        }
        if (llama_vocab_is_eog(vocab, t)) break;
        llama_sampler_accept(grammar, t);
        out += piece(vocab, t);
        if (llama_decode(h->ctx, llama_batch_get_one(&t, 1)) != 0) break;
        h->past.push_back(t);
        if (h->abort.load()) break;
        if (!report(env, listener, onToken, i + 1)) break;
    }
    llama_sampler_free(grammar);
    if (h->abort.load()) return nullptr;

    jbyteArray arr = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(arr, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return arr;
}

}  // namespace

extern "C" {

/**
 * Runs [prompt] (already in the model's chat format) from an empty memory and returns the reply
 * as UTF-8 bytes, constrained by the GBNF [grammar]. [listener].onToken(count) is called after
 * every token; returning false from it stops early. Returns null on failure.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeGenerate(JNIEnv *env, jobject, jlong ptr, jstring jprompt, jstring jgrammar, jint maxTokens, jobject listener) {
    auto *h = handle(ptr);
    if (h == nullptr) return nullptr;
    h->abort.store(false);
    std::vector<llama_token> tokens = tokenize(env, h, jprompt, true);
    if (tokens.empty()) return nullptr;
    if ((uint32_t) tokens.size() + (uint32_t) maxTokens > llama_n_ctx(h->ctx)) {
        LOGE("Prompt too long: %d tokens", (int) tokens.size());
        return nullptr;
    }
    llama_memory_clear(llama_get_memory(h->ctx), true);
    h->past.clear();
    jmethodID onToken = token_method(env, listener);
    if (!read_tokens(env, h, tokens, listener, onToken)) return nullptr;
    return write_reply(env, h, jgrammar, maxTokens, listener, onToken);
}

/**
 * Keeps the first [keep] tokens in memory (all when negative), reads [text] after them and writes
 * a reply under [grammar]. With [keep] 0 the memory starts empty and [text] starts a new
 * conversation. This is how a chat goes on without reading the whole video again.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeContinue(JNIEnv *env, jobject, jlong ptr, jint keep, jstring jtext, jstring jgrammar, jint maxTokens, jobject listener) {
    auto *h = handle(ptr);
    if (h == nullptr) return nullptr;
    h->abort.store(false);
    if (keep >= 0 && (size_t) keep < h->past.size()) {
        if (keep == 0) llama_memory_clear(llama_get_memory(h->ctx), true);
        else if (!llama_memory_seq_rm(llama_get_memory(h->ctx), 0, keep, -1)) {
            LOGE("Couldn't trim memory");
            return nullptr;
        }
        h->past.resize(keep);
    }
    std::vector<llama_token> tokens = tokenize(env, h, jtext, h->past.empty());
    if (h->past.size() + tokens.size() + (size_t) maxTokens > llama_n_ctx(h->ctx)) {
        LOGE("Too long: %d in memory, %d new", (int) h->past.size(), (int) tokens.size());
        return nullptr;
    }
    jmethodID onToken = token_method(env, listener);
    if (!read_tokens(env, h, tokens, listener, onToken)) return nullptr;
    return write_reply(env, h, jgrammar, maxTokens, listener, onToken);
}

/** How many tokens are in memory. */
JNIEXPORT jint JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeTokens(JNIEnv *, jobject, jlong ptr) {
    auto *h = handle(ptr);
    return h == nullptr ? -1 : (jint) h->past.size();
}

/** Saves the first [count] tokens of memory to [path]. */
JNIEXPORT jboolean JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeSave(JNIEnv *env, jobject, jlong ptr, jstring jpath, jint count) {
    auto *h = handle(ptr);
    if (h == nullptr || count <= 0 || (size_t) count > h->past.size()) return JNI_FALSE;
    if ((size_t) count < h->past.size()) {
        llama_memory_seq_rm(llama_get_memory(h->ctx), 0, count, -1);
        h->past.resize(count);
    }
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    bool ok = llama_state_save_file(h->ctx, path, h->past.data(), h->past.size());
    env->ReleaseStringUTFChars(jpath, path);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/** Restores memory saved by nativeSave. Returns the tokens in memory, or -1. */
JNIEXPORT jint JNICALL
Java_com_reelcap_app_smart_LlamaLib_nativeRestore(JNIEnv *env, jobject, jlong ptr, jstring jpath) {
    auto *h = handle(ptr);
    if (h == nullptr) return -1;
    std::vector<llama_token> tokens(llama_n_ctx(h->ctx));
    size_t n = 0;
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    llama_memory_clear(llama_get_memory(h->ctx), true);
    bool ok = llama_state_load_file(h->ctx, path, tokens.data(), tokens.size(), &n);
    env->ReleaseStringUTFChars(jpath, path);
    if (!ok) {
        llama_memory_clear(llama_get_memory(h->ctx), true);
        h->past.clear();
        return -1;
    }
    tokens.resize(n);
    h->past = tokens;
    return (jint) n;
}

}  // extern "C"
