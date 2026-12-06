#include "flutter_window.h"

#include <optional>
#include <shellapi.h>
#include "resource.h"

namespace {
constexpr UINT tray_message = WM_APP + 20;
constexpr UINT tray_show = 1, tray_exit = 2;
}

#include "flutter/generated_plugin_registrant.h"

FlutterWindow::FlutterWindow(const flutter::DartProject& project)
    : project_(project) {}

FlutterWindow::~FlutterWindow() {}

bool FlutterWindow::AddTrayIcon() {
  NOTIFYICONDATA data{}; data.cbSize = sizeof(data);
  data.hWnd = GetHandle(); data.uID = 1;
  data.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP | NIF_SHOWTIP;
  data.uCallbackMessage = tray_message;
  data.hIcon = LoadIcon(GetModuleHandle(nullptr), MAKEINTRESOURCE(IDI_APP_ICON));
  wcscpy_s(data.szTip, L"Audiowav - Audio en segundo plano");
  tray_added_ = Shell_NotifyIcon(NIM_ADD, &data) != FALSE;
  if (tray_added_) { data.uVersion = NOTIFYICON_VERSION_4; Shell_NotifyIcon(NIM_SETVERSION, &data); }
  return tray_added_;
}
void FlutterWindow::Restore() {
  ShowWindow(GetHandle(), IsIconic(GetHandle()) ? SW_RESTORE : SW_SHOW);
  SetForegroundWindow(GetHandle());
  if (audio_plugin_) audio_plugin_->SetVisible(true);
}

bool FlutterWindow::OnCreate() {
  if (!Win32Window::OnCreate()) {
    return false;
  }

  RECT frame = GetClientArea();

  // The size here must match the window dimensions to avoid unnecessary surface
  // creation / destruction in the startup path.
  flutter_controller_ = std::make_unique<flutter::FlutterViewController>(
      frame.right - frame.left, frame.bottom - frame.top, project_);
  // Ensure that basic setup of the controller was successful.
  if (!flutter_controller_->engine() || !flutter_controller_->view()) {
    return false;
  }
  RegisterPlugins(flutter_controller_->engine());
  audio_plugin_ = std::make_unique<DesktopAudioPlugin>(flutter_controller_->engine()->messenger(), GetHandle());
  taskbar_created_ = RegisterWindowMessage(L"TaskbarCreated");
  AddTrayIcon();
  SetChildContent(flutter_controller_->view()->GetNativeWindow());

  flutter_controller_->engine()->SetNextFrameCallback([&]() {
    this->Show();
  });

  // Flutter can complete the first frame before the "show window" callback is
  // registered. The following call ensures a frame is pending to ensure the
  // window is shown. It is a no-op if the first frame hasn't completed yet.
  flutter_controller_->ForceRedraw();

  return true;
}

void FlutterWindow::OnDestroy() {
  if (tray_added_) {
    NOTIFYICONDATA data{}; data.cbSize = sizeof(data); data.hWnd = GetHandle(); data.uID = 1;
    Shell_NotifyIcon(NIM_DELETE, &data); tray_added_ = false;
  }
  audio_plugin_.reset();
  if (flutter_controller_) {
    flutter_controller_ = nullptr;
  }

  Win32Window::OnDestroy();
}

LRESULT
FlutterWindow::MessageHandler(HWND hwnd, UINT const message,
                              WPARAM const wparam,
                              LPARAM const lparam) noexcept {
  if (message == WM_CLOSE) {
    if (tray_added_ || AddTrayIcon()) {
      if (audio_plugin_) audio_plugin_->SetVisible(false);
      ShowWindow(hwnd, SW_HIDE);
    } else {
      // Never leave an invisible app without a reachable tray icon.
      ShowWindow(hwnd, SW_MINIMIZE);
    }
    return 0;
  }
  if (message == WM_APP + 21) { Restore(); return 0; }
  if (message == taskbar_created_ && taskbar_created_ != 0) {
    if (!AddTrayIcon() && !IsWindowVisible(hwnd)) Restore();
    return 0;
  }
  if (message == tray_message) {
    const UINT action = LOWORD(lparam);
    if (action == NIN_SELECT || action == NIN_KEYSELECT || action == WM_LBUTTONDBLCLK) Restore();
    if (action == WM_CONTEXTMENU || action == WM_RBUTTONUP) {
      HMENU menu = CreatePopupMenu();
      AppendMenu(menu, MF_STRING, tray_show, L"Mostrar Audiowav");
      AppendMenu(menu, MF_SEPARATOR, 0, nullptr);
      AppendMenu(menu, MF_STRING, tray_exit, L"Salir y detener audio");
      POINT point; GetCursorPos(&point); SetForegroundWindow(hwnd);
      const UINT selected = TrackPopupMenu(menu, TPM_RETURNCMD | TPM_RIGHTBUTTON, point.x, point.y, 0, hwnd, nullptr);
      DestroyMenu(menu); PostMessage(hwnd, WM_NULL, 0, 0);
      if (selected == tray_show) Restore();
      if (selected == tray_exit) DestroyWindow(hwnd);
    }
    return 0;
  }
  if (message == WM_QUERYENDSESSION) return TRUE;
  if (message == WM_ENDSESSION && wparam) { DestroyWindow(hwnd); return 0; }
  if (audio_plugin_ && (message == WM_SIZE || message == WM_ACTIVATE))
    audio_plugin_->SetVisible(IsWindowVisible(hwnd) && !IsIconic(hwnd) &&
        (message != WM_ACTIVATE || LOWORD(wparam) != WA_INACTIVE));
  // Give Flutter, including plugins, an opportunity to handle window messages.
  if (flutter_controller_) {
    std::optional<LRESULT> result =
        flutter_controller_->HandleTopLevelWindowProc(hwnd, message, wparam,
                                                      lparam);
    if (result) {
      return *result;
    }
  }

  switch (message) {
    case WM_FONTCHANGE:
      if (flutter_controller_) flutter_controller_->engine()->ReloadSystemFonts();
      break;
  }

  return Win32Window::MessageHandler(hwnd, message, wparam, lparam);
}
