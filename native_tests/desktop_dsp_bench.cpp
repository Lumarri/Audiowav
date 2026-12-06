#include "audio_dsp.h"
#include <array>
#include <chrono>
#include <cmath>
#include <iomanip>
#include <iostream>

int main() {
  constexpr int rate = 48000, frames = 480, blocks = 6000;
  for (int mode = 0; mode < 3; ++mode) {
    audiowav::DesktopDsp dsp(rate);
    audiowav::DesktopSettings settings;
    settings.enabled = mode != 2;
    settings.bands = {6, -4, 8, 3, 6}; settings.bass = .8; settings.gain = 3;
    settings.reverb.enabled = true; settings.reverb.decay = 2.6f;
    settings.reverb.wet = .8f; settings.reverb.earlyLevel = .7f;
    dsp.Configure(settings);
    std::array<float, frames * 2> buffer{};
    double max_us = 0;
    const auto started = std::chrono::steady_clock::now();
    for (int block = 0; block < blocks; ++block) {
      for (int i = 0; i < frames; ++i) {
        const float value = mode == 0 ? static_cast<float>(.03 * std::sin((block * frames + i) * .057)) :
            (block == 0 && i == 0 ? .03f : 0.f);
        buffer[i * 2] = value; buffer[i * 2 + 1] = -value;
      }
      const auto before = std::chrono::steady_clock::now();
      dsp.Process(buffer.data(), frames);
      const double elapsed = std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - before).count();
      if (elapsed > max_us) max_us = elapsed;
    }
    const double elapsed = std::chrono::duration<double>(std::chrono::steady_clock::now() - started).count();
    std::cout << (mode == 0 ? "active" : mode == 1 ? "tail_silence" : "bypass") << std::fixed << std::setprecision(3)
        << " audio_seconds=60 wall_seconds=" << elapsed << " max_block_us=" << max_us << '\n';
  }
}
