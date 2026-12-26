#include <android/asset_manager_jni.h>
#include <jni.h>
#include <whisper.h>
#include <algorithm>
#include <atomic>
#include <cstring>
#include <memory>
#include <vector>

static std::atomic<jlong> cancelledThrough(0);

extern "C" JNIEXPORT void JNICALL
Java_app_relay_practice_Whisper_cancel(JNIEnv *, jobject, jlong token) {
    auto old = cancelledThrough.load();
    while (old < token && !cancelledThrough.compare_exchange_weak(old, token)) {}
}

static bool cancelled(void *data) {
    return *static_cast<jlong *>(data) <= cancelledThrough.load();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_relay_practice_Whisper_decode(JNIEnv *env, jobject self, jobject assets,
                                       jshortArray pcm, jlong token, jboolean russian) try {
    if (!assets || !pcm || cancelled(&token)) return false;
    const int count = env->GetArrayLength(pcm);
    // whisper.cpp discards clips shorter than 100 ms. Keep the same upper
    // bound as the Android importer and check it before loading the model.
    if (count < WHISPER_SAMPLE_RATE / 10 || count > 600 * WHISPER_SAMPLE_RATE) return false;
    auto manager = AAssetManager_fromJava(env, assets);
    if (!manager) return false;
    std::unique_ptr<AAsset, decltype(&AAsset_close)> model(
        AAssetManager_open(manager, "ggml-base-q5_1.bin", AASSET_MODE_BUFFER), AAsset_close);
    if (!model) return false;
    auto buffer = AAsset_getBuffer(model.get());
    if (!buffer) return false;
    auto config = whisper_context_default_params();
    config.use_gpu = false;
    std::unique_ptr<whisper_context, decltype(&whisper_free)> context(
        whisper_init_from_buffer_with_params(const_cast<void *>(buffer),
            AAsset_getLength64(model.get()), config), whisper_free);
    model.reset();
    if (!context || cancelled(&token)) return false;

    std::vector<float> audio(count);
    jshort block[4096];
    for (int i = 0; i < count; i += 4096) {
        if (cancelled(&token)) return false;
        const int n = std::min(count - i, 4096);
        env->GetShortArrayRegion(pcm, i, n, block);
        if (env->ExceptionCheck()) return false;
        for (int k = 0; k < n; ++k) audio[i+k] = block[k] / 32768.f;
    }
    auto params = whisper_full_default_params(WHISPER_SAMPLING_BEAM_SEARCH);
    params.language = russian ? "ru" : "auto";
    params.n_threads = 3;
    params.beam_search.beam_size = 3;
    params.temperature_inc = 0.0f;
    params.print_progress = params.print_realtime = params.print_timestamps = false;
    params.no_context = true;
    params.token_timestamps = true;
    params.max_len = 58;
    params.suppress_blank = true;
    params.suppress_nst = true;
    struct Progress { JNIEnv *env; jobject receiver; jmethodID method; };
    auto method = env->GetMethodID(env->GetObjectClass(self), "progress", "(I)V");
    if (!method) return false;
    Progress progress{env, self, method};
    // whisper_full reports progress synchronously on the calling thread.
    params.progress_callback_user_data = &progress;
    params.progress_callback = [](whisper_context *, whisper_state *, int value, void *data) {
        auto &p = *static_cast<Progress *>(data);
        if (!p.env->ExceptionCheck()) p.env->CallVoidMethod(p.receiver, p.method, value);
    };
    params.split_on_word = true;
    params.abort_callback = cancelled;
    params.abort_callback_user_data = &token;
    if (cancelled(&token) || whisper_full(context.get(), params, audio.data(), count) != 0 || env->ExceptionCheck()) return false;

    auto cls = env->GetObjectClass(self);
    if (!cls) return false;
    auto onSegment = env->GetMethodID(cls, "segment", "(II[B)V");
    if (!onSegment) return false;
    for (int i = 0; i < whisper_full_n_segments(context.get()); ++i) {
        if (cancelled(&token)) return false;
        const char *text = whisper_full_get_segment_text(context.get(), i);
        const auto length = static_cast<jsize>(strlen(text));
        auto bytes = env->NewByteArray(length);
        if (!bytes) return false;
        env->SetByteArrayRegion(bytes, 0, length, reinterpret_cast<const jbyte *>(text));
        if (env->ExceptionCheck()) return false;
        env->CallVoidMethod(self, onSegment,
            static_cast<jint>(whisper_full_get_segment_t0(context.get(), i) * 10),
            static_cast<jint>(whisper_full_get_segment_t1(context.get(), i) * 10), bytes);
        env->DeleteLocalRef(bytes);
        if (env->ExceptionCheck()) return false;
    }
    return !cancelled(&token);
} catch (...) {
    // Never unwind C++ exceptions (e.g. vector allocation failure) into ART.
    // Kotlin keeps the original pause-based intervals when decoding fails.
    return false;
}
