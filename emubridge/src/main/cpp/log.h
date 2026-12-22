#pragma once

#include <cstdarg>

namespace pocket {
enum class LogLevel { Debug, Info, Warn, Error };
void logv(LogLevel level, const char* tag, const char* fmt, va_list ap);
void log(LogLevel level, const char* fmt, ...) __attribute__((format(printf, 2, 3)));
}  // namespace pocket

#define LOGD(...) ::pocket::log(::pocket::LogLevel::Debug, __VA_ARGS__)
#define LOGI(...) ::pocket::log(::pocket::LogLevel::Info, __VA_ARGS__)
#define LOGW(...) ::pocket::log(::pocket::LogLevel::Warn, __VA_ARGS__)
#define LOGE(...) ::pocket::log(::pocket::LogLevel::Error, __VA_ARGS__)
