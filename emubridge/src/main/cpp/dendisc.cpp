// libdendisc.so: random access to .chd discs for the game library (title, disc ID and icon), using
// libchdr (BSD-3-Clause) from the core's source tree. Kept apart from libpocketbridge.so so the
// library screen never loads the emulator.
#include <jni.h>
#include <libchdr/chd.h>
#include <unistd.h>

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <vector>

namespace {
struct Disc {
    FILE* file = nullptr;
    chd_file* chd = nullptr;
    uint32_t hunkBytes = 0, unitBytes = 0, cached = UINT32_MAX;
    std::vector<uint8_t> hunk;
    ~Disc() {
        if (chd) chd_close(chd);
        if (file) fclose(file);
    }
    // PSP discs are 2048-byte sectors: "createdvd" stores them as is, "createcd" in 2448-byte frames.
    bool sector(uint64_t index, uint8_t* out) {
        const uint64_t pos = index * unitBytes;
        const uint32_t h = uint32_t(pos / hunkBytes);
        if (h != cached) {
            if (chd_read(chd, h, hunk.data()) != CHDERR_NONE) { cached = UINT32_MAX; return false; }
            cached = h;
        }
        memcpy(out, hunk.data() + pos % hunkBytes, 2048);
        return true;
    }
};
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_quillandcell_portableden_bridge_ChdDisc_nativeOpen(JNIEnv*, jclass, jint fd) {
    int own = dup(fd);
    if (own < 0) return 0;
    auto* d = new Disc;
    d->file = fdopen(own, "rb");
    if (!d->file) { close(own); delete d; return 0; }
    if (chd_open_file(d->file, CHD_OPEN_READ, nullptr, &d->chd) != CHDERR_NONE) { d->chd = nullptr; delete d; return 0; }
    const chd_header* h = chd_get_header(d->chd);
    d->hunkBytes = h->hunkbytes;
    d->unitBytes = h->unitbytes;
    if (d->unitBytes < 2048 || d->hunkBytes < d->unitBytes || d->hunkBytes % d->unitBytes || d->hunkBytes > (64u << 20)) { delete d; return 0; }
    d->hunk.resize(d->hunkBytes);
    return reinterpret_cast<jlong>(d);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_quillandcell_portableden_bridge_ChdDisc_nativeRead(JNIEnv* env, jclass, jlong handle, jlong pos, jbyteArray out, jint len) {
    auto* d = reinterpret_cast<Disc*>(handle);
    if (!d || pos < 0 || len <= 0 || env->GetArrayLength(out) < len) return -1;
    uint8_t s[2048];
    jint done = 0;
    while (done < len) {
        const uint64_t at = uint64_t(pos) + done;
        if (!d->sector(at / 2048, s)) break;
        const jint off = jint(at % 2048), n = std::min<jint>(2048 - off, len - done);
        env->SetByteArrayRegion(out, done, n, reinterpret_cast<jbyte*>(s + off));
        done += n;
    }
    return done;
}

extern "C" JNIEXPORT void JNICALL
Java_com_quillandcell_portableden_bridge_ChdDisc_nativeClose(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Disc*>(handle);
}
