<p align="center">
  <img src="ios/IpadDisplay/Assets.xcassets/AppIcon.appiconset/ikon.png" width="112" alt="Blood Display icon">
</p>

<h1 align="center">Blood Display</h1>

<p align="center">English · <a href="README.id.md">Bahasa Indonesia</a></p>

<p align="center">Turn an iPad or Android device into a second screen for your Linux laptop, over the cable or encrypted Wi-Fi.</p>

<p align="center">
  <a href="https://github.com/okuru-id/blood-display/releases/latest"><img src="https://img.shields.io/github/v/release/okuru-id/blood-display?label=release" alt="Latest release"></a>
  <a href="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml"><img src="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml/badge.svg?branch=main" alt="iPad app build and test status"></a>
</p>

<p align="center">
  <a href="#install">Install</a> · <a href="#getting-started">Getting started</a> · <a href="#troubleshooting">Troubleshooting</a> · <a href="#status-and-limits">Status and limits</a> · <a href="#building-from-source">Building from source</a> · <a href="#license">License</a>
</p>

![The Blood Display window on the laptop: choosing an iPad, connected, and Blood control mode](docs/window.png)

<p align="center"><sub>The Blood Display window on the laptop, with example iPad names and numbers.</sub></p>

Blood Display is a program on the laptop and an app on the iPad or Android device. The two connect directly, with no server in between. Both are in English and Indonesian, and follow the language of the laptop and the device.

## Features

- **Extra screen.** The iPad becomes a second GNOME screen, at the iPad's full resolution and aiming for 60 frames per second.
- **Cable or Wi-Fi.** Wi-Fi is paired once with a 6-digit code, and everything is then encrypted (TLS 1.3). If the cable is unplugged, the picture moves to Wi-Fi without moving your windows.
- **Touch and iPad keyboard.** Tap, drag, pinch and scroll on the iPad, and type with a keyboard attached to it.
- **Blood control.** The laptop's pointer and keyboard cross over to the iPad through Bluetooth, with no app on the iPad.
- **Graphics card encoding.** Uses NVENC on NVIDIA cards, and x264 on other laptops.

## Requirements

| | |
|---|---|
| **Laptop** | Ubuntu 26.04 with GNOME (Wayland), 64-bit Intel or AMD |
| **iPad** | iPadOS 17.4 or later |
| **Android** | Android 13 or later (API 33); a USB cable connects through `adb`, see [On Android](#on-android) |
| **Apple account** | to sign the iPad app, see [On the iPad](#on-the-ipad) |

## Install

### On the laptop

```sh
curl -fsSL https://raw.githubusercontent.com/okuru-id/blood-display/main/install.sh | sh
```

[The script](install.sh) downloads the `.deb` package from the latest release, checks it against `SHA256SUMS.txt`, and installs it with `apt`. Run it again to update.

| | |
|---|---|
| `curl` is missing | `sudo apt install curl` |
| Install without the script | download the `.deb` from [Releases](https://github.com/okuru-id/blood-display/releases/latest), then `sudo apt install ./blood-display_*_amd64.deb` |
| Remove | `sudo apt remove blood-display` |

### On the iPad

The app in Releases is **not signed**, and an iPad refuses such an app. Sign it with your own Apple account first, in one of these ways.

#### Option 1: from Ubuntu, with an Apple Developer certificate

You need a development certificate as a `.p12` file, and a `.mobileprovision` profile that includes your iPad. Both are made at [developer.apple.com](https://developer.apple.com/account/resources/) with an Apple Developer Program membership.

1. Install the tools, once, then open a new terminal:

   ```sh
   sudo apt install -y curl usbmuxd pipx
   pipx install pymobiledevice3 && pipx ensurepath
   curl -fsSL -o /tmp/zsign.tgz https://github.com/zhlynn/zsign/releases/download/v1.1.2/zsign-linux-x86_64.tar.gz
   echo "d55e6a8650949a260892a9687ac1dfe4a9c79c2e3ecfe00a0eeb09b7b694282e  /tmp/zsign.tgz" | sha256sum -c - && sudo tar xzf /tmp/zsign.tgz -C /usr/local/bin zsign
   ```

2. Plug in the iPad, unlock it, and tap **Trust**. Run `pymobiledevice3 amfi reveal-developer-mode`, then turn on **Developer Mode** on the iPad, in Settings > Privacy & Security.

3. Download the app from the latest release:

   ```sh
   release=https://github.com/okuru-id/blood-display/releases/latest/download
   curl -fsSLO "$release/SHA256SUMS.txt"
   ipa=$(sed -n 's/.*  \(.*\.ipa\)$/\1/p' SHA256SUMS.txt)
   curl -fsSLO "$release/$ipa" && sha256sum -c --ignore-missing SHA256SUMS.txt
   ```

4. Sign and install it. Set `-b` to the App ID in your profile, and use the same App ID every time you update, so the Wi-Fi pairing is kept:

   ```sh
   read -rsp ".p12 password: " password
   zsign -k certificate.p12 -p "$password" -m profile.mobileprovision -b com.example.blooddisplay -o signed.ipa "$ipa"
   pymobiledevice3 apps install --developer signed.ipa
   ```

#### Option 2: from a Mac, with a free Apple account

1. Download this repository, then open `ios/IpadDisplay.xcodeproj` in Xcode 16 or later.
2. In the **IpadDisplay** target > **Signing & Capabilities**, tick **Automatically manage signing**, choose your own **Team**, and change **Bundle Identifier** to a name nobody uses yet, such as `com.yourname.blooddisplay`.
3. Plug in the iPad, turn on **Developer Mode** when asked, choose that iPad as the destination, and press **Run**.
4. If the iPad does not trust the app yet, open Settings > General > VPN & Device Management and trust your account.

With a free account, the app stops opening [after 7 days](https://developer.apple.com/support/compare-memberships/). Press **Run** again to renew it.

### On Android

Build the APK from source ([`android/`](android/README.md)) and install it:

```sh
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Over the cable, the laptop reaches the app through `adb`. Turn on **USB debugging** in Android's developer options, plug in the cable, and run `adb devices` once: it starts adb on the laptop, and Android asks whether to allow this computer. Then press **Connect** on the laptop. There is no `adb forward` to run by hand.

Over Wi-Fi it works like the iPad: turn on **Wi-Fi connection** in the app, press **Pair** on the laptop, tap **Pair a laptop** on Android, then type its 6-digit code on the laptop.

## Getting started

1. Open **Blood Display** on the iPad and on the laptop.
2. Plug the iPad into the laptop, then press **Connect** on the laptop.
3. Arrange the screens in the Blood Display window or in Settings > Displays.

**Without the cable:** turn on **Wi-Fi connection** in the iPad app, press **Pair** on the laptop, tap **Pair a laptop** on the iPad, then type its 6-digit code on the laptop. You only do this once.

**Blood control:** choose **Blood control** on the laptop, press **Pair an iPad**, then tap your laptop's name in Settings > Bluetooth on the iPad. After that, press **Turn on** and push the pointer into the edge of the screen to cross over. **Super+Shift+Esc** always brings it back to the laptop.

**Language:** both follow the language of the system, Indonesian when that is set and English for everything else. After changing it in Ubuntu, log out and in again. On the iPad, the app can also have a language of its own, in its page in Settings, when the iPad has more than one language.

If something does not work, `blood-display doctor` checks your laptop without changing anything. Changes in each version are in the [changelog](CHANGELOG.md).

## Troubleshooting

### Wi-Fi connects briefly then drops (TDLS bug on some Wi-Fi drivers)

On some Linux Wi-Fi drivers (such as `rtw89_8852be`), TDLS (Tunneled Direct Link Setup) can fail to install its encryption key while leaving a stuck `TDLS peer: yes` entry. The device still appears in Blood Display (because discovery uses multicast through the access point), but direct traffic between the laptop and the device stops working.

1. Find your Wi-Fi interface name with `iw dev` (replace `<iface>` below with that name).

2. Check for stuck TDLS entries and key errors:

   ```sh
   iw dev <iface> station dump | grep -E "Station|TDLS|tx failed"
   journalctl -b -u wpa_supplicant | grep TDLS
   ```

   Signs of this issue are `TDLS peer: yes` with rising `tx failed` counts and `Failed to set TPK to the driver` in the log.

3. Disable TDLS and reassociate to clear the stuck peer entries:

   ```sh
   sudo wpa_cli -i <iface> set tdls_disabled 1
   sudo wpa_cli -i <iface> reassociate
   ```

   Wait a few seconds, then check `iw dev <iface> station dump | grep -E "Station|TDLS"` again. Only the access point should remain (`TDLS peer: no`). If the connection still fails, toggle Wi-Fi off and on on the phone or tablet to clear its side of the session.

4. To keep TDLS disabled after reconnecting or rebooting, add a NetworkManager dispatcher script:

   ```sh
   sudo tee /etc/NetworkManager/dispatcher.d/99-disable-tdls >/dev/null <<'EOF'
   #!/bin/sh
   iface=<iface>
   if [ "$1" = "$iface" ] && [ "$2" = "up" ]; then
       /usr/sbin/wpa_cli -i "$iface" set tdls_disabled 1 >/dev/null 2>&1 || true
   fi
   EOF
   sudo chmod +x /etc/NetworkManager/dispatcher.d/99-disable-tdls
   ```

## Status and limits

Blood Display is still experimental.

| Part | Tried on |
|---|---|
| Extra screen over the cable | a real iPad; the Android emulator through `adb` |
| Blood control through Bluetooth | a real iPad; its pointer speed setting only in simulation |
| Picture and pointer over Wi-Fi | a real iPad and a real Android device |
| Unplugging the cable and going on over Wi-Fi | a simulated iPad and Android, and the Android emulator |
| Touch and iPad keyboard | the iPad simulator and a simulated iPad, not yet a real iPad |
| Android app (cable, touch) | the Android emulator, not yet a real Android device |

- GNOME on Wayland only. KDE, X11 and other distributions are not supported yet.
- Apple Pencil pressure and tilt are not used yet: the Pencil works like a mouse.
- The cable connection is not encrypted. The Wi-Fi connection is.

## Building from source

| Folder | Contents |
|---|---|
| [`linux/`](linux/README.md) | the laptop program, written in [Blood](https://github.com/anomalyco/blood) with some C |
| [`ios/`](ios/README.md) | the iPad app, written in Swift |
| [`android/`](android/README.md) | the Android app, written in Kotlin |
| [`docs/`](docs/pengembangan.md) | how releases are made, and development notes |

The build and test commands are in each folder's README. Those pages are in Indonesian.

## License

The two folders are separate programs.

- **`linux/`:** [GPL-3.0](linux/LICENSE). Its protocol follows [OpenDisplay](https://github.com/peetzweg/opendisplay); other sources are named in [`linux/README.md`](linux/README.md#lisensi).
- **`ios/` and `android/`:** no license has been chosen yet, and the GPL-3.0 above does not apply to them.
