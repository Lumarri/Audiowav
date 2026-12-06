#include "flutter_window.h"
#include <cmath>
#include <filesystem>
#include <fstream>

// Opt-in integration test: real Flutter window, generated quiet fixture, real
// WASAPI output. No capture, user media or preference changes.
int FlutterWindow::BackgroundSelfTest(const std::wstring& report) {
  std::ofstream log{std::filesystem::path(report)};
  if (!log || !audio_plugin_) return 90;
  auto check = [&](bool ok, const char* text) {
    log << (ok ? "PASS " : "FAIL ") << text << std::endl; return ok;
  };
  auto pump = [](int milliseconds) {
    const auto end = GetTickCount64() + milliseconds;
    MSG msg{};
    while (GetTickCount64() < end) {
      while (PeekMessage(&msg, nullptr, 0, 0, PM_REMOVE)) {
        if (msg.message == WM_QUIT) return false;
        TranslateMessage(&msg); DispatchMessage(&msg);
      }
      Sleep(10);
    }
    return true;
  };
  auto fixture = std::filesystem::path(report); fixture += L".wav";
  {
    std::ofstream wave(fixture, std::ios::binary);
    const uint32_t rate = 48000, size = rate * 120 * 2;
    const uint32_t riff = 36 + size, fmt = 16, bytes = rate * 2;
    const uint16_t pcm = 1, channels = 1, align = 2, bits = 16;
    auto write = [&](const auto& value) { wave.write(reinterpret_cast<const char*>(&value), sizeof(value)); };
    wave.write("RIFF", 4); write(riff); wave.write("WAVEfmt ", 8); write(fmt);
    write(pcm); write(channels); write(rate); write(bytes); write(align); write(bits);
    wave.write("data", 4); write(size);
    for (uint32_t i = 0; i < rate * 120; ++i) {
      const int16_t sample = static_cast<int16_t>(12 * std::sin(i * 6.283185307 * 330 / rate));
      write(sample);
    }
  }
  auto& audio = audio_plugin_->AudioForTest();
  audiowav::DesktopSettings settings;
  settings.enabled = true; settings.bands = {6, -4, 8, 3, 6}; settings.bass = .8;
  settings.reverb.enabled = true; settings.reverb.decay = 20; settings.reverb.wet = .8f;
  audio.Configure(settings); audio.Open(fixture.wstring());
  bool ok = pump(4000) && check(audio.Snapshot().frames > 48000, "Audio starts in real Flutter window");
  const HWND hwnd = GetHandle();
  const auto baseline = audio.Snapshot();
  auto phase = [&](const char* name, int seconds) {
    const auto start = audio.Snapshot().frames;
    for (int i = 0; i < seconds * 10 && ok; ++i) {
      settings.reverb.size = static_cast<float>(40 + i % 61);
      settings.reverb.predelay = static_cast<float>(i % 101);
      audio.Configure(settings); ok = pump(100);
    }
    const auto state = audio.Snapshot();
    log << name << " frames=" << state.frames << " maxBlockUs=" << state.max_micros
        << " underruns=" << state.underruns << " error=" << state.error << std::endl;
    ok = check(ok && IsWindow(hwnd) && state.running && state.error.empty() &&
        state.frames - start >= seconds * 48000 * .9, name) && ok;
  };
  if (ok) {
    ShowWindow(hwnd, SW_MINIMIZE); phase("20 seconds minimized with live parameter changes", 20);
    if (ok) { Restore(); pump(500); SendMessage(hwnd, WM_CLOSE, 0, 0);
      ok = check(IsWindow(hwnd) && !IsWindowVisible(hwnd), "Close hides to tray without destroying audio"); }
    if (ok) phase("30 seconds hidden in tray with live parameter changes", 30);
    if (ok) { Restore(); phase("10 seconds after restore", 10); }
    // WA_INACTIVE must not refocus the Flutter child when another window owns focus.
    HWND other = CreateWindowEx(0, L"STATIC", L"Audiowav focus test", WS_POPUP,
        0, 0, 1, 1, nullptr, nullptr, GetModuleHandle(nullptr), nullptr);
    if (other) {
      SetFocus(other); SendMessage(hwnd, WM_ACTIVATE, WA_INACTIVE, reinterpret_cast<LPARAM>(other));
      ok = check(GetFocus() == other, "Switching away does not steal keyboard focus") && ok;
      DestroyWindow(other);
    } else ok = false;
    const auto final = audio.Snapshot();
    ok = check(final.underruns - baseline.underruns <= 2, "Background output stayed within underrun budget (<=2)") && ok;
  }
  audio.Stop();
  ok = check(!audio.Snapshot().running, "Explicit stop joins worker cleanly") && ok;
  if (ok) {
    wchar_t executable[32768]; GetModuleFileName(nullptr, executable, 32768);
    std::wstring command = L"\"" + std::wstring(executable) + L"\" --audio-test-tone";
    STARTUPINFO startup{}; startup.cb = sizeof(startup);
    startup.dwFlags = STARTF_USESHOWWINDOW; startup.wShowWindow = SW_HIDE;
    PROCESS_INFORMATION child{};
    ok = check(CreateProcess(nullptr, command.data(), nullptr, nullptr, FALSE,
        CREATE_NO_WINDOW, nullptr, nullptr, &startup, &child) != FALSE,
        "Generated external audio source started");
    if (ok) {
      pump(500); audio.StartApp(child.dwProcessId, "Audiowav generated source");
      SendMessage(hwnd, WM_CLOSE, 0, 0);
      phase("15 seconds process capture hidden in tray", 15);
      const auto state = audio.Snapshot();
      ok = check(state.signal && state.ready && state.error.empty(),
          "External capture keeps receiving signal in background") && ok;
      audio.Stop();
      TerminateProcess(child.hProcess, 0); WaitForSingleObject(child.hProcess, 3000);
      CloseHandle(child.hThread); CloseHandle(child.hProcess);
    }
  }
  DeleteFile(fixture.c_str());
  DestroyWindow(hwnd);
  log << "Result=" << (ok ? 0 : 1) << std::endl;
  return ok ? 0 : 1;
}
