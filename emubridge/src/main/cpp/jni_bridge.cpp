// JNI surface of :emubridge. Kotlin side: com.quillandcell.portableden.bridge.NativeBridge.
// Methods are bound with RegisterNatives so a signature mismatch fails loudly at load time.
#include <android/native_window_jni.h>
#include <jni.h>

#include <string>
#include <vector>

#include "emu_session.h"
#include "log.h"

using pocket::EmuSession;

namespace {

std::string str(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

jstring nStart(JNIEnv* env, jclass, jstring coreLib, jstring systemDir, jstring saveDir) {
    std::string err;
    if (EmuSession::instance().start(str(env, coreLib), str(env, systemDir), str(env, saveDir), &err))
        return nullptr;
    return env->NewStringUTF(err.c_str());
}

void nStop(JNIEnv*, jclass) { EmuSession::instance().stop(); }

jstring nLoadGame(JNIEnv* env, jclass, jstring path) {
    std::string err = EmuSession::instance().loadGame(str(env, path));
    return err.empty() ? nullptr : env->NewStringUTF(err.c_str());
}

void nSetOption(JNIEnv* env, jclass, jstring key, jstring value) {
    EmuSession::instance().setOption(str(env, key), str(env, value));
}

void nSetSurface(JNIEnv* env, jclass, jobject surface) {
    ANativeWindow* w = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    EmuSession::instance().setSurface(w);
    if (w) ANativeWindow_release(w);  // session took its own reference
}

void nSetPaused(JNIEnv*, jclass, jboolean paused) { EmuSession::instance().setPaused(paused); }
void nRedraw(JNIEnv*, jclass) { EmuSession::instance().redraw(); }
void nReset(JNIEnv*, jclass) { EmuSession::instance().reset(); }
void nSetFastForward(JNIEnv*, jclass, jint speed) { EmuSession::instance().setFastForward(speed); }

void nSetInput(JNIEnv*, jclass, jint port, jint buttons, jint lx, jint ly, jint rx, jint ry) {
    auto clamp = [](jint v) { return static_cast<int16_t>(v < -32768 ? -32768 : (v > 32767 ? 32767 : v)); };
    EmuSession::instance().host().setInput(static_cast<unsigned>(port), static_cast<uint32_t>(buttons), clamp(lx),
                                           clamp(ly), clamp(rx), clamp(ry));
}

jboolean nSaveState(JNIEnv* env, jclass, jstring path) { return EmuSession::instance().saveState(str(env, path)); }
jboolean nLoadState(JNIEnv* env, jclass, jstring path) { return EmuSession::instance().loadState(str(env, path)); }
void nSetRewind(JNIEnv*, jclass, jint ms) { EmuSession::instance().setRewind(ms); }
jint nRewindStep(JNIEnv*, jclass) { return EmuSession::instance().rewindStep(); }
void nSetScaleMode(JNIEnv*, jclass, jint mode) { EmuSession::instance().setScaleMode(mode); }
jboolean nReloadCheats(JNIEnv*, jclass) { return EmuSession::instance().reloadCheats(); }

// Returns [width, height, argb...] or null.
jintArray nCaptureFrame(JNIEnv* env, jclass) {
    std::vector<uint32_t> argb;
    unsigned w = 0, h = 0;
    if (!EmuSession::instance().captureFrame(argb, w, h) || argb.empty()) return nullptr;
    jintArray out = env->NewIntArray(static_cast<jsize>(argb.size() + 2));
    if (!out) return nullptr;  // not enough memory: the pending OutOfMemoryError reaches Kotlin
    jint wh[2] = {static_cast<jint>(w), static_cast<jint>(h)};
    env->SetIntArrayRegion(out, 0, 2, wh);
    env->SetIntArrayRegion(out, 2, static_cast<jsize>(argb.size()), reinterpret_cast<const jint*>(argb.data()));
    return out;
}

// [framesRun, videoFrames, hwFrames, swFrames, dupeFrames, audioFrames, audioNonSilent, width, height]
jlongArray nGetStats(JNIEnv* env, jclass) {
    auto& s = EmuSession::instance().host().stats();
    jlong v[9] = {(jlong)s.framesRun.load(), (jlong)s.videoFrames.load(), (jlong)s.hwFrames.load(),
                  (jlong)s.swFrames.load(),  (jlong)s.dupeFrames.load(),  (jlong)s.audioFrames.load(),
                  (jlong)s.audioNonSilent.load(), (jlong)s.lastWidth.load(), (jlong)s.lastHeight.load()};
    jlongArray out = env->NewLongArray(9);
    env->SetLongArrayRegion(out, 0, 9, v);
    return out;
}

jboolean nContextLost(JNIEnv*, jclass) { return EmuSession::instance().contextLost(); }
void nSetScreenFilter(JNIEnv*, jclass, jint filter) { EmuSession::instance().setScreenFilter(filter); }
void nSetVolume(JNIEnv*, jclass, jfloat v) { EmuSession::instance().setVolume(v); }

jint nGetRumble(JNIEnv*, jclass, jint port) {
    return EmuSession::instance().host().rumbleStrength(static_cast<unsigned>(port));
}

jstring nCoreName(JNIEnv* env, jclass) {
    return env->NewStringUTF(EmuSession::instance().host().coreName().c_str());
}

const JNINativeMethod kMethods[] = {
    {"nativeStart", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", (void*)nStart},
    {"nativeStop", "()V", (void*)nStop},
    {"nativeLoadGame", "(Ljava/lang/String;)Ljava/lang/String;", (void*)nLoadGame},
    {"nativeSetOption", "(Ljava/lang/String;Ljava/lang/String;)V", (void*)nSetOption},
    {"nativeSetSurface", "(Landroid/view/Surface;)V", (void*)nSetSurface},
    {"nativeSetPaused", "(Z)V", (void*)nSetPaused},
    {"nativeRedraw", "()V", (void*)nRedraw},
    {"nativeReset", "()V", (void*)nReset},
    {"nativeSetFastForward", "(I)V", (void*)nSetFastForward},
    {"nativeSetInput", "(IIIIII)V", (void*)nSetInput},
    {"nativeSaveState", "(Ljava/lang/String;)Z", (void*)nSaveState},
    {"nativeLoadState", "(Ljava/lang/String;)Z", (void*)nLoadState},
    {"nativeSetRewind", "(I)V", (void*)nSetRewind},
    {"nativeRewindStep", "()I", (void*)nRewindStep},
    {"nativeSetScaleMode", "(I)V", (void*)nSetScaleMode},
    {"nativeReloadCheats", "()Z", (void*)nReloadCheats},
    {"nativeCaptureFrame", "()[I", (void*)nCaptureFrame},
    {"nativeGetStats", "()[J", (void*)nGetStats},
    {"nativeGetRumble", "(I)I", (void*)nGetRumble},
    {"nativeSetScreenFilter", "(I)V", (void*)nSetScreenFilter},
    {"nativeContextLost", "()Z", (void*)nContextLost},
    {"nativeSetVolume", "(F)V", (void*)nSetVolume},
    {"nativeCoreName", "()Ljava/lang/String;", (void*)nCoreName},
};

}  // namespace

void installSafVfs(JavaVM* vm, JNIEnv* env);  // jni_vfs.cpp

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass cls = env->FindClass("com/quillandcell/portableden/bridge/NativeBridge");
    if (!cls) return JNI_ERR;
    if (env->RegisterNatives(cls, kMethods, sizeof(kMethods) / sizeof(kMethods[0])) != JNI_OK) return JNI_ERR;
    installSafVfs(vm, env);
    return JNI_VERSION_1_6;
}
