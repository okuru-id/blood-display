# Changelog

English · [Bahasa Indonesia](CHANGELOG.id.md)

Every change to Blood Display that its users will notice, newest version first. How to write it is in [AGENTS.md](AGENTS.md#menulis-changelog).

## 0.12.1 (2026-12-30)

A smoother pointer on Android, and unplugging the cable no longer ends the picture. Update the laptop and the Android app together.

### Action needed

- Reinstall the Android app: over the cable, this version needs app 0.2.1, and app 0.2.1 needs this version on the laptop. Pairing for Wi-Fi stays.

### Added

- On Android, **Show numbers while connected** now also tells how many pointer positions arrive each second, the gaps between them, and whether they come over UDP, and how often the pointer is drawn.
- `blood-display run --cable ID` starts with one device on the cable and may go on over Wi-Fi, as the window does.

### Changed

- The laptop's own iPad control, which works through Bluetooth, is now called **Blood control** in the window and `blood-control` in the terminal.
- `adb forward` no longer has to be run by hand for Android over the cable. Run `adb devices` once, so that adb is running.

### Fixed

- The pointer on Android moves without recalculating the whole window at every step, and Android's Wi-Fi radio is kept awake while the laptop's screen is shown. Both could make it stutter.
- Over Wi-Fi, the Android app evens out the pointer's movement when the network, or a laptop busy encoding a picture, delivers its positions in bunches. The pointer follows the mouse up to 50 ms later for it, less on a calm network. Over the cable nothing is held back.
- While the laptop's screen is shown, Android is asked to keep its display at the highest refresh rate. Many devices lower it when nobody touches the screen.
- On Android, every picture now appears as soon as it is decoded, instead of waiting for the next one.
- When the cable is unplugged, a device that is paired for Wi-Fi goes on over Wi-Fi again when it was connected from the window, and back when the cable returns. This had stopped working in 0.11.0, and now works for Android too.
- With several devices connected, each one comes back as itself: a lost connection no longer continues on another iPad or Android.
- A device that is on the cable and on Wi-Fi at once is shown once while it is connected, so **Connect** can no longer take the screen away from itself.

### Security

- Over the cable, the Android app now only accepts adb. Before, any other app on the same Android could connect to it, show a picture, and receive touches and keys.

### Not yet tested

- The evened-out pointer, unplugging the cable, and the new cable connection have been tried on the Android emulator and with simulated devices, not yet on a real Android or iPad.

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
