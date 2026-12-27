// Engine.kt's side of klm.cpp. All of it runs on one thread, the app's worker.
#include <jni.h>
#define KLM_LIBRARY
#include "klm.cpp"

static std::mt19937 rng{std::random_device{}()};

#define ENGINE(type, name) extern "C" JNIEXPORT type JNICALL Java_io_github_djmcc34_klmchat_Engine_##name

ENGINE(void, load)(JNIEnv* env, jobject, jint fd, jlong from, jlong size) {
    try {
        static bool loaded = false;  // the process can outlive the screen
        if (!loaded) { load(fd, from, (size_t)size); init_tokens(); init(); loaded = true; }
        reset();
    } catch (const std::exception& e) { env->ThrowNew(env->FindClass("java/io/IOException"), e.what()); }
}
ENGINE(jboolean, say)(JNIEnv* env, jobject, jbyteArray text, jint room) {
    string s(env->GetArrayLength(text), 0); env->GetByteArrayRegion(text, 0, (jsize)s.size(), (jbyte*)&s[0]);
    pool.start(); return say("", s, room);
}
ENGINE(jboolean, read)(JNIEnv*, jobject) { return read(); }
ENGINE(jbyteArray, next)(JNIEnv* env, jobject) {
    const string* w = next(0.3f, 0.9f, rng); if (!w) return nullptr;
    jbyteArray out = env->NewByteArray((jsize)w->size()); if (out) env->SetByteArrayRegion(out, 0, (jsize)w->size(), (const jbyte*)w->data());
    return out;
}
ENGINE(void, undo)(JNIEnv*, jobject) { undo(); }
ENGINE(void, rest)(JNIEnv*, jobject) { pool.stop(); }
ENGINE(void, reset)(JNIEnv*, jobject) { reset(); }
