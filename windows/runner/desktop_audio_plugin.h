#pragma once
#include <flutter/method_channel.h>
#include <flutter/encodable_value.h>
#include <flutter/binary_messenger.h>
#include "windows_audio.h"
#include <condition_variable>

class DesktopAudioPlugin {
 public:
  DesktopAudioPlugin(flutter::BinaryMessenger* messenger, HWND window);
  ~DesktopAudioPlugin();
  void SetVisible(bool visible);
  audiowav::WindowsAudio& AudioForTest() { return audio_; }
 private:
  void Handle(const flutter::MethodCall<flutter::EncodableValue>& call,
      std::unique_ptr<flutter::MethodResult<flutter::EncodableValue>> result);
  flutter::EncodableValue Snapshot();
  void Configure();
  void Save();
  void Service();
  HWND window_;
  std::unique_ptr<flutter::MethodChannel<flutter::EncodableValue>> channel_;
  flutter::EncodableMap settings_;
  std::vector<audiowav::AudioApp> apps_;
  std::vector<audiowav::AudioDevice> devices_;
  std::string output_id_;
  std::mutex service_mutex_;
  std::condition_variable service_wake_;
  bool stopping_ = false, visible_ = true;
  std::vector<uint8_t> pending_save_;
  std::chrono::steady_clock::time_point save_at_;
  std::vector<audiowav::AudioApp> cached_apps_;
  std::vector<audiowav::AudioDevice> cached_devices_;
  float cached_volume_ = .5f;
  std::thread service_;
  audiowav::WindowsAudio audio_;
};
