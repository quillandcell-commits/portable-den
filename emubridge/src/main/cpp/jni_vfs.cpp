// Bridges the native VFS (core/vfs.h) to Kotlin's SafVfs, which resolves
// "/saf/<folderId>/<relative path>" inside a Storage Access Framework tree and
// returns a detached file descriptor. Called from whichever core thread opens a
// file (load thread, async CD thread...), so threads are attached on demand.
#include <android/log.h>
#include <jni.h>
#include <pthread.h>

#include "vfs.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "portableden-vfs", __VA_ARGS__)

namespace {
JavaVM* g_vm = nullptr;
jclass g_safVfs = nullptr;             // global ref, resolved on a Java thread in JNI_OnLoad
jmethodID g_openFd = nullptr, g_stat = nullptr, g_list = nullptr;
pthread_key_t g_detachKey;

// Returns a JNIEnv for this thread, attaching it (and detaching on thread exit) if needed.
JNIEnv* env() {
    JNIEnv* e = nullptr;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&e), JNI_VERSION_1_6) == JNI_OK) return e;
#ifdef __ANDROID__
    if (g_vm->AttachCurrentThread(&e, nullptr) != JNI_OK) return nullptr;   // NDK: JNIEnv**
#else
    if (g_vm->AttachCurrentThread(reinterpret_cast<void**>(&e), nullptr) != JNI_OK) return nullptr;
#endif
    pthread_setspecific(g_detachKey, e);   // non-null value => destructor runs at thread exit
    return e;
}

class SafVfsProvider : public pocket::VfsProvider {
public:
    int openFd(const std::string& path, bool write) override {
        JNIEnv* e = env();
        if (!e) return -1;
        jstring jp = e->NewStringUTF(path.c_str());
        jint fd = e->CallStaticIntMethod(g_safVfs, g_openFd, jp, jboolean(write));
        e->DeleteLocalRef(jp);
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); return -1; }
        return fd;
    }
    bool stat(const std::string& path, int64_t* size, bool* isDir) override {
        JNIEnv* e = env();
        if (!e) return false;
        jstring jp = e->NewStringUTF(path.c_str());
        auto arr = static_cast<jlongArray>(e->CallStaticObjectMethod(g_safVfs, g_stat, jp));
        e->DeleteLocalRef(jp);
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); return false; }
        if (!arr) return false;
        jlong v[2] = {0, 0};
        e->GetLongArrayRegion(arr, 0, 2, v);
        e->DeleteLocalRef(arr);
        *size = v[0];
        *isDir = v[1] != 0;
        return true;
    }
    bool list(const std::string& path, std::vector<std::string>* out) override {
        JNIEnv* e = env();
        if (!e) return false;
        jstring jp = e->NewStringUTF(path.c_str());
        auto arr = static_cast<jobjectArray>(e->CallStaticObjectMethod(g_safVfs, g_list, jp));
        e->DeleteLocalRef(jp);
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); return false; }
        if (!arr) return false;
        const jsize n = e->GetArrayLength(arr);
        for (jsize i = 0; i < n; ++i) {
            auto s = static_cast<jstring>(e->GetObjectArrayElement(arr, i));
            const char* c = e->GetStringUTFChars(s, nullptr);
            if (c) { out->emplace_back(c); e->ReleaseStringUTFChars(s, c); }
            e->DeleteLocalRef(s);
        }
        e->DeleteLocalRef(arr);
        return true;
    }
};
}  // namespace

// Called from JNI_OnLoad (jni_bridge.cpp), on a Java thread that can see the app's classes.
void installSafVfs(JavaVM* vm, JNIEnv* e) {
    g_vm = vm;
    pthread_key_create(&g_detachKey, [](void*) { g_vm->DetachCurrentThread(); });
    jclass c = e->FindClass("com/quillandcell/portableden/bridge/SafVfs");
    if (!c) { e->ExceptionClear(); LOGE("SafVfs class not found"); return; }
    g_safVfs = static_cast<jclass>(e->NewGlobalRef(c));
    g_openFd = e->GetStaticMethodID(g_safVfs, "openFd", "(Ljava/lang/String;Z)I");
    g_stat = e->GetStaticMethodID(g_safVfs, "stat", "(Ljava/lang/String;)[J");
    g_list = e->GetStaticMethodID(g_safVfs, "list", "(Ljava/lang/String;)[Ljava/lang/String;");
    if (!g_openFd || !g_stat || !g_list) { e->ExceptionClear(); LOGE("SafVfs methods missing"); return; }
    pocket::setVfsProvider(std::make_shared<SafVfsProvider>(), "/saf/");
}
