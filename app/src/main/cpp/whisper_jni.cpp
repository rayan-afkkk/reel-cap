// JNI bridge between Kotlin (com.reelcap.app.whisper.WhisperLib) and whisper.cpp.
// One native handle per loaded model. All calls for a handle are made from a single
// Kotlin thread (WhisperEngine's dispatcher), except nativeAbort which only flips an atomic.

#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <cstring>
#include <string>
#include <vector>
#include "whisper.h"

#define TAG "ReelCapWhisper"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

struct Handle {
    whisper_context *ctx = nullptr;
    std::atomic<bool> abort{false};
};

struct ProgressCtx {
    JNIEnv *env;
    jobject listener;
    jmethodID onProgress;
};

void progress_cb(whisper_context *, whisper_state *, int progress, void *user_data) {
    auto *p = static_cast<ProgressCtx *>(user_data);
    if (p == nullptr || p->listener == nullptr) return;
    p->env->CallVoidMethod(p->listener, p->onProgress, (jint) progress);
    if (p->env->ExceptionCheck()) p->env->ExceptionClear();
}

bool abort_cb(void *user_data) {
    auto *h = static_cast<Handle *>(user_data);
    return h != nullptr && h->abort.load();
}

Handle *handle(jlong ptr) { return reinterpret_cast<Handle *>(ptr); }

void silent_log(ggml_log_level, const char *, void *) {}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeInit(JNIEnv *env, jobject, jstring modelPath) {
    whisper_log_set(silent_log, nullptr);
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(modelPath, path);
    if (ctx == nullptr) {
        LOGE("Failed to load model");
        return 0;
    }
    auto *h = new Handle();
    h->ctx = ctx;
    return reinterpret_cast<jlong>(h);
}

// How sure the voice detector (Silero, run by whisper.cpp) is that someone is talking, 0..1 for each 512
// samples of 16 kHz sound. Loads, listens and frees in one go; null when the model can't be used.
JNIEXPORT jfloatArray JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeVoice(JNIEnv *env, jobject, jbyteArray model, jfloatArray pcm) {
    whisper_log_set(silent_log, nullptr);
    struct Bytes { const char *data; size_t size; size_t at; };
    jbyte *raw = env->GetByteArrayElements(model, nullptr);
    if (raw == nullptr) return nullptr;
    Bytes bytes{reinterpret_cast<const char *>(raw), (size_t) env->GetArrayLength(model), 0};
    whisper_model_loader loader{};
    loader.context = &bytes;
    loader.read = [](void *c, void *out, size_t n) -> size_t {
        auto *b = static_cast<Bytes *>(c);
        size_t k = b->size - b->at < n ? b->size - b->at : n;
        memcpy(out, b->data + b->at, k);
        b->at += k;
        return k;
    };
    loader.eof = [](void *c) -> bool { auto *b = static_cast<Bytes *>(c); return b->at >= b->size; };
    loader.close = [](void *) {};
    whisper_vad_context_params vp = whisper_vad_default_context_params();
    // Always one: the network is tiny and runs once for every 32 ms, so more threads mostly wait for each other,
    // and on a busy phone that wait made it over a hundred times slower.
    vp.n_threads = 1;
    vp.use_gpu = false;
    whisper_vad_context *vad = whisper_vad_init_with_params(&loader, vp);
    env->ReleaseByteArrayElements(model, raw, JNI_ABORT);
    if (vad == nullptr) {
        LOGE("Failed to load the voice detector");
        return nullptr;
    }
    jsize n = env->GetArrayLength(pcm);
    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    bool ok = data != nullptr && whisper_vad_detect_speech(vad, data, n);
    if (data != nullptr) env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
    jfloatArray out = nullptr;
    if (ok) {
        int count = whisper_vad_n_probs(vad);
        out = env->NewFloatArray(count);
        if (out != nullptr) env->SetFloatArrayRegion(out, 0, count, whisper_vad_probs(vad));
    }
    whisper_vad_free(vad);
    return out;
}

JNIEXPORT void JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeFree(JNIEnv *, jobject, jlong ptr) {
    Handle *h = handle(ptr);
    if (h == nullptr) return;
    if (h->ctx != nullptr) whisper_free(h->ctx);
    delete h;
}

JNIEXPORT void JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeAbort(JNIEnv *, jobject, jlong ptr) {
    Handle *h = handle(ptr);
    if (h != nullptr) h->abort.store(true);
}

// How sure the model is of each language, one number per whisper language id, added up over the 30 s stretches
// that begin at [starts] (in samples).
JNIEXPORT jfloatArray JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeLanguages(JNIEnv *env, jobject, jlong ptr,
                                                        jfloatArray pcm, jintArray starts, jint nThreads) {
    Handle *h = handle(ptr);
    if (h == nullptr) return nullptr;
    h->abort.store(false);
    const jsize total = env->GetArrayLength(pcm);
    std::vector<jint> from(env->GetArrayLength(starts));
    env->GetIntArrayRegion(starts, 0, (jsize) from.size(), from.data());
    const int count = whisper_lang_max_id() + 1;
    std::vector<float> sum(count, 0.0f);
    bool heard = false;
    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    for (jint at : from) {
        if (h->abort.load()) break;
        if (at < 0 || at >= total) continue;
        const jsize n = total - at < 30 * WHISPER_SAMPLE_RATE ? total - at : 30 * WHISPER_SAMPLE_RATE;
        if (whisper_pcm_to_mel(h->ctx, data + at, n, nThreads) != 0) continue;
        std::vector<float> probs(count, 0.0f);
        if (whisper_lang_auto_detect(h->ctx, 0, nThreads, probs.data()) < 0) continue;
        for (int i = 0; i < count; ++i) sum[i] += probs[i];
        heard = true;
    }
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
    if (!heard) return nullptr;
    jfloatArray out = env->NewFloatArray(count);
    if (out != nullptr) env->SetFloatArrayRegion(out, 0, count, sum.data());
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeLanguageCode(JNIEnv *env, jobject, jint id) {
    const char *code = whisper_lang_str(id);
    return code == nullptr ? nullptr : env->NewStringUTF(code);
}

// [beam] above 1 keeps that many versions of each sentence open and takes the likeliest one; slower. In [sung]
// sound the model is often unsure whether it is a voice, and likes to write "[MUSIC]" or "(singing)" in place of the
// words: a stretch is only left out when it is almost certain that nobody speaks, and those signs can't be written.
JNIEXPORT jint JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeTranscribe(JNIEnv *env, jobject, jlong ptr,
                                                         jfloatArray pcm, jstring language,
                                                         jint nThreads, jstring prompt,
                                                         jint beam, jboolean sung,
                                                         jobject listener) {
    Handle *h = handle(ptr);
    if (h == nullptr) return -1;
    h->abort.store(false);

    whisper_full_params params = whisper_full_default_params(beam > 1 ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    if (beam > 1) params.beam_search.beam_size = beam;
    params.no_speech_thold = sung ? 0.9f : 0.6f;
    params.suppress_nst = sung;
    params.n_threads = nThreads;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_special = false;
    params.print_timestamps = false;
    params.translate = false;
    params.no_context = true;
    params.single_segment = false;
    // Word level timestamps: one segment per word.
    params.token_timestamps = true;
    params.max_len = 1;
    params.split_on_word = true;
    params.suppress_blank = true;

    const char *lang = env->GetStringUTFChars(language, nullptr);
    std::string langStr(lang);
    env->ReleaseStringUTFChars(language, lang);
    params.language = langStr.c_str();

    std::string promptStr;
    if (prompt != nullptr) {
        const char *p = env->GetStringUTFChars(prompt, nullptr);
        promptStr = p;
        env->ReleaseStringUTFChars(prompt, p);
        if (!promptStr.empty()) params.initial_prompt = promptStr.c_str();
    }

    ProgressCtx pctx{env, listener, nullptr};
    if (listener != nullptr) {
        jclass cls = env->GetObjectClass(listener);
        pctx.onProgress = env->GetMethodID(cls, "onProgress", "(I)V");
        params.progress_callback = progress_cb;
        params.progress_callback_user_data = &pctx;
    }
    params.abort_callback = abort_cb;
    params.abort_callback_user_data = h;

    jsize n = env->GetArrayLength(pcm);
    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    int rc = whisper_full(h->ctx, params, data, n);
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
    if (h->abort.load()) return -2;
    return rc;
}

JNIEXPORT jstring JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeDetectedLanguage(JNIEnv *env, jobject, jlong ptr) {
    Handle *h = handle(ptr);
    if (h == nullptr) return nullptr;
    int id = whisper_full_lang_id(h->ctx);
    if (id < 0) return nullptr;
    return env->NewStringUTF(whisper_lang_str(id));
}

JNIEXPORT jint JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeSegmentCount(JNIEnv *, jobject, jlong ptr) {
    Handle *h = handle(ptr);
    return h == nullptr ? 0 : whisper_full_n_segments(h->ctx);
}

JNIEXPORT jbyteArray JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeSegmentText(JNIEnv *env, jobject, jlong ptr, jint i) {
    // Returned as raw UTF-8 bytes: whisper can split multi-byte characters across tokens and
    // NewStringUTF would abort on invalid modified-UTF-8.
    Handle *h = handle(ptr);
    const char *text = whisper_full_get_segment_text(h->ctx, i);
    jsize len = (jsize) strlen(text);
    jbyteArray out = env->NewByteArray(len);
    env->SetByteArrayRegion(out, 0, len, reinterpret_cast<const jbyte *>(text));
    return out;
}

JNIEXPORT jlong JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeSegmentT0(JNIEnv *, jobject, jlong ptr, jint i) {
    return whisper_full_get_segment_t0(handle(ptr)->ctx, i) * 10;  // centiseconds -> ms
}

JNIEXPORT jlong JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeSegmentT1(JNIEnv *, jobject, jlong ptr, jint i) {
    return whisper_full_get_segment_t1(handle(ptr)->ctx, i) * 10;
}

JNIEXPORT jfloat JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeSegmentProb(JNIEnv *, jobject, jlong ptr, jint i) {
    whisper_context *ctx = handle(ptr)->ctx;
    int nTokens = whisper_full_n_tokens(ctx, i);
    whisper_token eot = whisper_token_eot(ctx);
    float sum = 0.0f;
    int count = 0;
    for (int t = 0; t < nTokens; ++t) {
        if (whisper_full_get_token_id(ctx, i, t) >= eot) continue;  // skip special tokens
        sum += whisper_full_get_token_p(ctx, i, t);
        ++count;
    }
    return count == 0 ? 0.0f : sum / (float) count;
}

JNIEXPORT jstring JNICALL
Java_com_reelcap_app_whisper_WhisperLib_nativeSystemInfo(JNIEnv *env, jobject) {
    return env->NewStringUTF(whisper_print_system_info());
}

}  // extern "C"
