// The emulation thread. Owns the EGL context, the renderer, Oboe and the LibretroHost,
// and runs the frame loop. Every other thread talks to it through post()/call(), so all
// core and GL work stays on one thread.
#pragma once
#include <chrono>
#include "rewind.h"

#include <atomic>
#include <condition_variable>
#include <deque>
#include <functional>
#include <future>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "egl_context.h"
#include "gl_renderer.h"
#include "libretro_host.h"
#include "oboe_audio.h"

struct ANativeWindow;

namespace pocket {

class EmuSession : public VideoFrontend {
public:
    static EmuSession& instance();

    bool start(const std::string& coreLib, const std::string& systemDir, const std::string& saveDir,
               std::string* error);
    void stop();  // flushes save RAM, tears everything down, joins the thread

    // Returns "" on success, else an error message.
    // `path` may be a real path or a "/saf/..." one served by vfs.h. Blocks until the game has booted.
    std::string loadGame(const std::string& path);
    void setOption(const std::string& key, const std::string& value);
    void setSurface(ANativeWindow* window);  // nullptr = surface destroyed
    void setPaused(bool paused);
    void redraw() { redraws_ = 8; }  // the window changed size: show the paused picture again
    void reset();
    bool saveState(const std::string& path);
    bool loadState(const std::string& path);
    // Rewind: keep a snapshot every intervalMs (0 = off). rewindStep() goes one snapshot back and
    // returns how many are left (-1 = none available).
    void setRewind(int intervalMs);
    int rewindStep();
    // 1 = normal; 2-8 = run that many frames per display frame (audio muted meanwhile).
    void setFastForward(int speed);
    bool captureFrame(std::vector<uint32_t>& argb, unsigned& w, unsigned& h);
    // How the picture fills the screen: 0 = fit, 1 = stretch, 2 = zoom (crop), 3 = whole pixels.
    void setScaleMode(int mode) { scale_.store(mode, std::memory_order_relaxed); }
    // See GlRenderer::Filter. Applies from the next frame.
    void setScreenFilter(int filter) { filter_.store(filter, std::memory_order_relaxed); }
    void setVolume(float v) { audio_.setVolume(v); }
    // The graphics driver was reset: nothing can be drawn any more in this process.
    bool contextLost() const { return egl_.lost(); }
    // The app rewrote this game's cheat file.
    bool reloadCheats();

    LibretroHost& host() { return LibretroHost::instance(); }

    // VideoFrontend
    bool acceptHwRender(retro_hw_render_callback& cb) override;
    void onFrame(const void* data, unsigned w, unsigned h, size_t pitch) override;
    void onAvInfo(const retro_system_av_info& av) override;

private:
    EmuSession() = default;
    void threadMain(std::promise<std::string> started, std::string coreLib, std::string systemDir,
                    std::string saveDir);
    /** False if the session is stopping: [fn] will never run. */
    bool post(std::function<void()> fn);
    template <typename R> R call(std::function<R()> fn);
    void drainCommands();
    void presentIfPossible();
    bool runUntilBooted();
    void applyResize();
    void recordRewind();
    void clearRewind();
    static uintptr_t currentFramebuffer();

    std::thread thread_;
    std::mutex mutex_;
    std::mutex saveMutex_;  // one state is written at a time, in the order they were asked for
    std::condition_variable cv_;
    std::deque<std::function<void()>> commands_;
    bool quit_ = false;
    std::atomic<bool> running_{false};
    bool paused_ = true;
    std::atomic<int> redraws_{0};

    EglContext egl_;
    GlRenderer renderer_;
    OboeAudio audio_;
    RewindBuffer rewind_{160u << 20};
    std::vector<uint8_t> rewindScratch_;
    std::future<void> rewindWork_;
    std::chrono::steady_clock::time_point lastRewind_{};
    int rewindIntervalMs_ = 0;
    bool refreshPicture_ = false;
    std::atomic<int> scale_{0};
    std::atomic<int> fastForward_{1};
    std::atomic<int> filter_{0};
    bool resizePending_ = false;
    unsigned pendingW_ = 0, pendingH_ = 0;
};

}  // namespace pocket
