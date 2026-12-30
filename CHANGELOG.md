# Changelog

English · [Bahasa Indonesia](CHANGELOG.id.md)

Every change to Blood Display that its users will notice, newest version first. How to write it is in [AGENTS.md](AGENTS.md#menulis-changelog).

## 0.11.1 (2026-12-30)

### Changed

- Labels and messages on the **Extra screen** page now say **Blood** instead of **iPad** where they apply to any device running Blood Display (while **iPad control** stays unchanged).

### Fixed

- The connected summary now reads **1 device connected** instead of **1 devices connected**.

## 0.11.0 (2026-12-30)

### Added

- You can now connect more than one iPad or Android device at the same time from the desktop window, with **Disconnect** per device and **Disconnect all** when several are active.
- Each connected device keeps its own status and live frame rate, delay, and rate inside its row, and USB devices are targeted by their own ID so cables and Wi-Fi sessions stay separate.

### Not yet tested

- Connecting two or more real devices at the same time has not been tried on physical hardware yet.

## 0.10.4 (2026-12-30)

### Fixed

- When more than one device is found over Wi-Fi, the list now stays in a fixed order instead of swapping rows between refreshes.

## 0.10.3 (2026-12-30)

### Fixed

- Android devices plugged in over USB now connect even when `usbmuxd` is not running (which is the default on Ubuntu when no iPad is plugged in), instead of failing or getting stuck trying Wi-Fi.
- During Wi-Fi pairing, the window now reports when the device cannot be reached instead of staying stuck on **Open the code page on the device**.

## 0.10.2 (2026-12-30)

### Fixed

- Android devices plugged in over USB are now shown and can connect even when port 9000 is already used by another program, by reusing an existing forward or picking a free local port.
- Android devices (such as Samsung phones) now appear over Wi-Fi, by asking with standard multicast queries and ignoring looped-back questions.

## 0.10.1 (2026-12-30)

### Fixed

- **Android detection:** the laptop now finds Android devices on the network as reliably as iPads. It asks from the mDNS port that Android answers, and no longer stops searching as soon as an iPad answers first.

## 0.10.0 (2026-12-30)

An Android app joins the iPad app.

### Added

- **Android app:** an Android phone or tablet can now be the laptop's second screen, over the cable (adb forward) or encrypted Wi-Fi. Install it with `adb install`, then press **Connect** on the laptop.
- **The laptop finds Androids too:** the window's list, `blood-display list` and `doctor` now show Android devices on the cable and on the network, next to iPads.

### Not yet tested

- The Android app has only been tried in an emulator with a simulated laptop (cable, video, touch). Wi-Fi pairing and the Android cursor path have unit tests but no run on a real Android device.

## 0.9.0 (2026-12-30)

Blood Display in English and Indonesian.

### Action needed

- Reinstall the iPad app, because the English text needs app 0.5.0. The pairing and settings stay.

### Added

- **Two languages:** the laptop window, its tray icon and notifications, and the iPad app are now in English and Indonesian. They follow the language of the laptop and the iPad: Indonesian where that is set, English everywhere else.

### Not yet tested

- The iPad app in both languages has only been tried in a simulator, and the laptop window only in a test session of GNOME.

## 0.8.0 (2026-12-30)

First public release.

### Added

- **Extra screen:** the iPad becomes the laptop's second screen, over the cable or encrypted Wi-Fi. Its position, sharpness and scale can be set.
- **Wi-Fi:** paired once with a 6-digit code. If the cable is unplugged, the screen moves to Wi-Fi and its windows stay in place.
- **Touch and iPad keyboard:** tap, drag, pinch, scroll and type right on the extra screen.
- **iPad control:** the laptop's pointer and keyboard cross over to the iPad through Bluetooth, with no app on the iPad.
- **Tray icon:** connect, disconnect and switch modes without opening the window.

### Not yet tested

- Wi-Fi, touch and the iPad keyboard have only been tried in a simulator. The screen over the cable and iPad control have been tried on a real iPad.
