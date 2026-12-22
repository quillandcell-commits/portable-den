#include "emu_session.h"

#include <android/native_window.h>

#include <fcntl.h>
#include <unistd.h>
#include <zlib.h>

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstring>

#include "log.h"

namespace pocket {

using Clock = std::chrono::steady_clock;

EmuSession& EmuSession::instance() {
    static EmuSession s;
    return s;
}

uintptr_t EmuSession::currentFramebuffer() { return instance().renderer_.hwFramebuffer(); }

// ------------------------------------------------------------------ thread plumbing
bool EmuSession::post(std::function<void()> fn) {
    {
        // stop() clears running_ under the same lock, so whatever gets in here is always run.
        std::lock_guard<std::mutex> lock(mutex_);
        if (!running_) return false;
        commands_.push_back(std::move(fn));
    }
    cv_.notify_all();
    return true;
}

template <typename R>
R EmuSession::call(std::function<R()> fn) {
    if (!running_) return R();  // never block on a thread that isn't there
    auto task = std::make_shared<std::packaged_task<R()>>(std::move(fn));
    auto fut = task->get_future();
    if (!post([task] { (*task)(); })) return R();  // stopping: nobody would ever answer
    return fut.get();
}

void EmuSession::drainCommands() {
    std::deque<std::function<void()>> cmds;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        cmds.swap(commands_);
    }
    for (auto& c : cmds) c();
}

// ------------------------------------------------------------------ public API
bool EmuSession::start(const std::string& coreLib, const std::string& systemDir, const std::string& saveDir,
                       std::string* error) {
    if (running_) return true;
    quit_ = false;
    paused_ = true;
    std::promise<std::string> started;
    auto fut = started.get_future();
    thread_ = std::thread(&EmuSession::threadMain, this, std::move(started), coreLib, systemDir, saveDir);
    std::string err = fut.get();
    if (!err.empty()) {
        if (thread_.joinable()) thread_.join();
        if (error) *error = err;
        return false;
    }
    running_ = true;
    return true;
}

void EmuSession::stop() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (!running_.exchange(false)) return;  // new posts are refused from here on
        quit_ = true;
    }
    cv_.notify_all();
    if (thread_.joinable()) thread_.join();  // teardown drains already-queued commands
}

std::string EmuSession::loadGame(const std::string& path) {
    if (!running_) return "emulator not started";
    return call<std::string>([this, path]() -> std::string {
        std::string err;
        // One game per process: the core can't start a second one cleanly.
        if (host().isGameLoaded()) return host().gamePath() == path ? "" : "Another game is still open. Close it and try again.";
        if (!host().loadGame(nullptr, 0, path, &err)) return err;
        if (host().usesHwRender()) {
            auto av = host().avInfo();
            if (!renderer_.ensureHwTarget(av.geometry.max_width, av.geometry.max_height))
                return "could not create render target";
            host().contextReset();  // the core creates its GL objects here (context is current)
        }
        // The core boots over many frames. Finish that now, so errors reach the player as words
        // and save states can be loaded as soon as this returns.
        if (!runUntilBooted()) {
            err = host().bootError();
            return err.empty() ? "The game could not be started." : err;
        }
        host().audio().clear();
        audio_.start(&host().audio(), static_cast<int>(host().avInfo().timing.sample_rate));
        return "";
    });
}

bool EmuSession::runUntilBooted() {
    const auto deadline = Clock::now() + std::chrono::seconds(45);
    while (Clock::now() < deadline) {
        host().runFrame();
        applyResize();
        const int state = host().bootState();
        if (state < 0) return false;
        if (state > 0) return true;
        std::this_thread::sleep_for(std::chrono::milliseconds(4));
    }
    return false;
}

void EmuSession::applyResize() {
    if (!resizePending_) return;
    resizePending_ = false;
    if (host().usesHwRender()) renderer_.ensureHwTarget(pendingW_, pendingH_);
}

void EmuSession::setOption(const std::string& key, const std::string& value) { host().options().set(key, value); }

void EmuSession::setSurface(ANativeWindow* window) {
    if (!running_) return;
    if (window) ANativeWindow_acquire(window);
    const bool posted = post([this, window] {
        if (window) {
            egl_.attachWindow(window);
            ANativeWindow_release(window);  // EglContext holds its own reference
            egl_.setSwapInterval(1);
            presentIfPossible();
        } else {
            egl_.detachWindow();
        }
    });
    if (!posted && window) ANativeWindow_release(window);
    if (!window) {
        // surfaceDestroyed() must not return before we stop using the window.
        call<bool>([] { return true; });
    }
}

void EmuSession::setPaused(bool paused) {
    post([this, paused] {
        paused_ = paused;
        audio_.setMuted(paused);
        if (paused) {
            host().audio().clear();
        }
    });
}

void EmuSession::reset() {
    post([this] { host().reset(); });
}

bool EmuSession::reloadCheats() {
    if (!running_.load()) return false;
    return call<bool>([this]() { return host().reloadCheats(); });
}

// ------------------------------------------------------------------ save states
// A state is ~40 MB of mostly repetitive memory. It is copied on the emulation thread (a short
// pause) and then compressed and written on the caller's thread, so the game keeps running.
namespace {
constexpr char kStateMagic[8] = {'P', 'D', 'E', 'N', 'S', 'T', '0', '1'};

bool writeState(const std::string& path, const std::vector<uint8_t>& data) {
    const std::string tmp = path + ".tmp";
    gzFile f = nullptr;
    {
        FILE* head = std::fopen(tmp.c_str(), "wb");
        if (!head) return false;
        const uint64_t size = data.size();
        const bool ok = std::fwrite(kStateMagic, 8, 1, head) == 1 && std::fwrite(&size, 8, 1, head) == 1;
        if (std::fclose(head) != 0 || !ok) { std::remove(tmp.c_str()); return false; }
    }
    f = gzopen(tmp.c_str(), "ab1");
    if (!f) { std::remove(tmp.c_str()); return false; }
    gzbuffer(f, 256 * 1024);
    size_t at = 0;
    bool ok = true;
    while (ok && at < data.size()) {
        const unsigned n = static_cast<unsigned>(std::min<size_t>(data.size() - at, 4u << 20));
        ok = gzwrite(f, data.data() + at, n) == static_cast<int>(n);
        at += n;
    }
    ok = gzclose(f) == Z_OK && ok;
    if (!ok) { std::remove(tmp.c_str()); return false; }
    return std::rename(tmp.c_str(), path.c_str()) == 0;
}

bool readState(const std::string& path, std::vector<uint8_t>& out) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    char magic[8];
    uint64_t size = 0;
    if (::read(fd, magic, 8) != 8 || std::memcmp(magic, kStateMagic, 8) != 0 || ::read(fd, &size, 8) != 8 ||
        size == 0 || size > (512ull << 20)) {
        ::close(fd);
        return false;
    }
    gzFile f = gzdopen(fd, "rb");  // starts at the current offset; owns fd
    if (!f) { ::close(fd); return false; }
    gzbuffer(f, 256 * 1024);
    out.resize(size);
    size_t at = 0;
    while (at < size) {
        const int n = gzread(f, out.data() + at, static_cast<unsigned>(std::min<uint64_t>(size - at, 4u << 20)));
        if (n <= 0) break;
        at += static_cast<size_t>(n);
    }
    gzclose(f);
    return at == size;
}
}  // namespace

bool EmuSession::saveState(const std::string& path) {
    // Leaving the game can ask for the same slot twice at once (going to the background, then closing).
    std::lock_guard<std::mutex> one(saveMutex_);
    std::vector<uint8_t> data;
    if (!call<bool>([&] { return host().bootState() == 1 && host().serialize(data); })) return false;
    return writeState(path, data);
}

bool EmuSession::loadState(const std::string& path) {
    std::vector<uint8_t> data;
    if (!readState(path, data)) return false;
    return call<bool>([&] {
        host().audio().clear();
        clearRewind();
        const bool ok = host().bootState() == 1 && host().unserialize(data);
        refreshPicture_ = ok;
        return ok;
    });
}

// ------------------------------------------------------------------ rewind
void EmuSession::setRewind(int intervalMs) {
    post([this, intervalMs] {
        rewindIntervalMs_ = intervalMs;
        if (intervalMs == 0) clearRewind();
    });
}

void EmuSession::clearRewind() {
    if (rewindWork_.valid()) rewindWork_.wait();
    rewind_.clear();
}

void EmuSession::recordRewind() {
    if (rewindIntervalMs_ == 0 || Clock::now() - lastRewind_ < std::chrono::milliseconds(rewindIntervalMs_)) return;
    // The delta is worked out on another thread; skip a beat if it is still busy.
    if (rewindWork_.valid() && rewindWork_.wait_for(std::chrono::seconds(0)) != std::future_status::ready) return;
    lastRewind_ = Clock::now();
    if (!host().serialize(rewindScratch_)) return;
    rewindWork_ = std::async(std::launch::async, [this] { rewind_.push(rewindScratch_); });
}

int EmuSession::rewindStep() {
    if (!running_) return -1;
    return call<int>([this] {
        if (rewindWork_.valid()) rewindWork_.wait();
        std::vector<uint8_t> state;
        const bool moved = rewind_.stepBack(state);
        if (state.empty() || !host().unserialize(state)) return -1;
        host().audio().clear();
        lastRewind_ = Clock::now();
        refreshPicture_ = true;
        return moved ? static_cast<int>(rewind_.depth()) : 0;
    });
}

bool EmuSession::captureFrame(std::vector<uint32_t>& argb, unsigned& w, unsigned& h) {
    return call<bool>([&] { return renderer_.readback(argb, w, h); });
}

void EmuSession::setFastForward(int speed) {
    speed = speed < 1 ? 1 : (speed > 8 ? 8 : speed);
    int old = fastForward_.exchange(speed);
    if (old == speed) return;
    host().setDiscardAudio(speed > 1);
    post([this] { host().audio().clear(); });  // ring clears are producer-side: emu thread
}

// ------------------------------------------------------------------ VideoFrontend
bool EmuSession::acceptHwRender(retro_hw_render_callback& cb) {
    const bool gles3 = cb.context_type == RETRO_HW_CONTEXT_OPENGLES3 ||
                       (cb.context_type == RETRO_HW_CONTEXT_OPENGLES_VERSION && cb.version_major == 3) ||
                       cb.context_type == RETRO_HW_CONTEXT_OPENGLES2;
    if (!gles3) return false;
    cb.get_current_framebuffer = &EmuSession::currentFramebuffer;
    cb.get_proc_address = &EglContext::procAddress;
    return true;
}

void EmuSession::onFrame(const void* data, unsigned w, unsigned h, size_t pitch) {
    if (data == nullptr) return;  // dupe: keep showing the previous frame
    if (data == RETRO_HW_FRAME_BUFFER_VALID)
        renderer_.markHardwareFrame(w, h);
    else
        renderer_.uploadSoftware(data, w, h, pitch, host().pixelFormat());
}

void EmuSession::onAvInfo(const retro_system_av_info& av) {
    // May arrive in the middle of retro_run(): never touch GL here, resize afterwards.
    resizePending_ = true;
    pendingW_ = av.geometry.max_width;
    pendingH_ = av.geometry.max_height;
}

void EmuSession::presentIfPossible() {
    if (!egl_.hasWindow()) return;
    int sw = 0, sh = 0;
    egl_.surfaceSize(sw, sh);
    if (sw <= 0 || sh <= 0) return;
    renderer_.present(sw, sh, host().avInfo().geometry.aspect_ratio,
                      filter_.load(std::memory_order_relaxed), scale_.load(std::memory_order_relaxed));
    egl_.swap();
}

// ------------------------------------------------------------------ the loop
void EmuSession::threadMain(std::promise<std::string> started, std::string coreLib, std::string systemDir,
                            std::string saveDir) {
    auto& h = host();
    if (!egl_.init()) {
        started.set_value("This device does not support OpenGL ES 3.0");
        return;
    }
    if (!renderer_.init()) {
        egl_.destroy();
        started.set_value("could not initialise the renderer");
        return;
    }
    h.setDirectories(systemDir, saveDir);
    h.setVideoFrontend(this);
    h.setAudioSync(false);  // time-based pacing; ring absorbs jitter (see ARCHITECTURE.md)
    std::string err;
    if (!h.open(coreLib, &err)) {
        renderer_.destroy();
        egl_.destroy();
        started.set_value(err.empty() ? "could not load core" : err);
        return;
    }
    started.set_value("");

    auto next = Clock::now();
    for (;;) {
        {
            std::unique_lock<std::mutex> lock(mutex_);
            const bool idle = paused_ || !h.isGameLoaded();
            if (idle && commands_.empty() && !quit_) cv_.wait_for(lock, std::chrono::milliseconds(50));
            if (quit_) break;
        }
        drainCommands();
        if (paused_ || !h.isGameLoaded()) {
            if (refreshPicture_ && h.isGameLoaded()) {  // show the loaded moment behind the menu
                refreshPicture_ = false;
                h.runFrame();
                h.runFrame();
                h.audio().clear();
                presentIfPossible();
            } else if (redraws_ > 0 && h.isGameLoaded()) {
                // The new size only arrives with a later swap, so this repeats for a few rounds (50 ms apart).
                --redraws_;
                presentIfPossible();
            }
            next = Clock::now();
            continue;
        }

        refreshPicture_ = false;
        const int frames = fastForward_.load(std::memory_order_relaxed);
        for (int i = 0; i < frames; ++i) {  // fast-forward: several emulated frames per shown frame
            h.runFrame();
            applyResize();
        }
        recordRewind();
        presentIfPossible();

        // Pace to the core's refresh rate (59.94/60 NTSC, 50 PAL). Swap-interval 1 may
        // already have blocked; sleep only for whatever is left of this frame's budget.
        double fps = h.avInfo().timing.fps > 1.0 ? h.avInfo().timing.fps : 60.0;
        next += std::chrono::duration_cast<Clock::duration>(std::chrono::duration<double>(1.0 / fps));
        auto now = Clock::now();
        if (next > now)
            std::this_thread::sleep_until(next);
        else if (now - next > std::chrono::milliseconds(100))
            next = now;  // fell far behind (slow device / debugger): don't try to catch up
    }

    // ---- teardown (same thread that owns GL + core)
    drainCommands();
    audio_.stop();
    clearRewind();
    h.contextDestroy();
    h.close();
    renderer_.destroy();
    egl_.destroy();
}

}  // namespace pocket
