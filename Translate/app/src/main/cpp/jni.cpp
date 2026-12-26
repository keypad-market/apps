// Between Engine.kt and slimt's C functions in bindings/slimt_wrapper.cpp. Texts are UTF-8 bytes: Java's own form of it differs.
#include <jni.h>
#include <malloc.h>

#include <string>

struct Translation {  // CTranslation in slimt_wrapper.cpp
    char* source;
    char* target;
    void* alignments;
    size_t alignment_count;
    void* alternatives;
    size_t alternatives_count;
};

extern "C" {
const char* slimt_last_error();
void* slimt_service_new(size_t workers, size_t cache_size);
void slimt_service_delete(void* service);
void* slimt_model_new(const char* model, const char* vocabulary, const char* shortlist, const char* ssplit, size_t encoder_layers,
                      size_t decoder_layers, size_t feed_forward_depth, size_t heads, const char* target_vocabulary);
void slimt_model_delete(void* model);
Translation* slimt_service_translate(void* service, void* model, const char* const* inputs, size_t count, bool alignment,
                                     void (*progress)(void*, size_t), void* data, const void* cancel);
void slimt_translations_delete(Translation* results, size_t count);
}

struct Loaded {
    void* service;
    void* model;
};

static void fail(JNIEnv* env) { env->ThrowNew(env->FindClass("java/io/IOException"), slimt_last_error()); }

extern "C" JNIEXPORT jlong JNICALL Java_io_github_djmcc34_translate_Engine_load(JNIEnv* env, jobject, jstring folder, jboolean two_vocabularies) {
    const char* chars = env->GetStringUTFChars(folder, nullptr);
    std::string at(chars);  // up to the dot, as in ".../es/to"
    env->ReleaseStringUTFChars(folder, chars);
    void* model = slimt_model_new((at + ".model").c_str(), (at + ".vocab").c_str(), (at + ".lex").c_str(), "", 0, 0, 0, 0,
                                  two_vocabularies ? (at + ".target").c_str() : nullptr);
    if (!model) return fail(env), 0;
    void* service = slimt_service_new(1, 0);  // more workers don't make one sentence faster
    if (!service) return slimt_model_delete(model), fail(env), 0;
    return reinterpret_cast<jlong>(new Loaded{service, model});
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_io_github_djmcc34_translate_Engine_translate(JNIEnv* env, jobject, jlong handle, jbyteArray text) {
    auto* loaded = reinterpret_cast<Loaded*>(handle);
    std::string source(env->GetArrayLength(text), 0);
    env->GetByteArrayRegion(text, 0, static_cast<jsize>(source.size()), reinterpret_cast<jbyte*>(source.data()));
    const char* input = source.c_str();
    Translation* result = slimt_service_translate(loaded->service, loaded->model, &input, 1, false, nullptr, nullptr, nullptr);
    if (!result) return fail(env), nullptr;
    std::string target(result->target ? result->target : "");
    slimt_translations_delete(result, 1);
    jbyteArray out = env->NewByteArray(static_cast<jsize>(target.size()));
    if (out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(target.size()), reinterpret_cast<const jbyte*>(target.data()));
    return out;
}

extern "C" JNIEXPORT void JNICALL Java_io_github_djmcc34_translate_Engine_free(JNIEnv*, jobject, jlong handle) {
    auto* loaded = reinterpret_cast<Loaded*>(handle);
    slimt_model_delete(loaded->model);
    slimt_service_delete(loaded->service);
    delete loaded;
    mallopt(M_PURGE, 0);  // in an app, Android otherwise keeps what was freed
}
