<p align="center">
  <img src="ios/IpadDisplay/Assets.xcassets/AppIcon.appiconset/ikon.png" width="112" alt="Blood Display icon">
</p>

<h1 align="center">Blood Display</h1>

<p align="center">English · <a href="README.id.md">Bahasa Indonesia</a></p>

<p align="center">Turn an iPad into a second screen for your Linux laptop, over the cable or encrypted Wi-Fi.</p>

<p align="center">
  <a href="https://github.com/okuru-id/blood-display/releases/latest"><img src="https://img.shields.io/github/v/release/okuru-id/blood-display?label=release" alt="Latest release"></a>
  <a href="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml"><img src="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml/badge.svg?branch=main" alt="iPad app build and test status"></a>
</p>

<p align="center">
  <a href="#install">Install</a> · <a href="#getting-started">Getting started</a> · <a href="#status-and-limits">Status and limits</a> · <a href="#building-from-source">Building from source</a> · <a href="#license">License</a>
</p>

![The Blood Display window on the laptop: choosing an iPad, connected, and iPad control mode](docs/window.png)

<p align="center"><sub>The Blood Display window on the laptop, with example iPad names and numbers.</sub></p>

Blood Display is a program on the laptop and an app on the iPad. The two connect directly, with no server in between. Both are in English and Indonesian, and follow the language of the laptop and the iPad.

## Features

- **Extra screen.** The iPad becomes a second GNOME screen, at the iPad's full resolution and aiming for 60 frames per second.
- **Cable or Wi-Fi.** Wi-Fi is paired once with a 6-digit code, and everything is then encrypted (TLS 1.3). If the cable is unplugged, the picture moves to Wi-Fi without moving your windows.
- **Touch and iPad keyboard.** Tap, drag, pinch and scroll on the iPad, and type with a keyboard attached to it.
- **iPad control.** The laptop's pointer and keyboard cross over to the iPad through Bluetooth, with no app on the iPad.
- **Graphics card encoding.** Uses NVENC on NVIDIA cards, and x264 on other laptops.

## Requirements

| | |
|---|---|
| **Laptop** | Ubuntu 26.04 with GNOME (Wayland), 64-bit Intel or AMD |
| **iPad** | iPadOS 17.4 or later |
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

## Getting started

1. Open **Blood Display** on the iPad and on the laptop.
2. Plug the iPad into the laptop, then press **Connect** on the laptop.
3. Arrange the screens in the Blood Display window or in Settings > Displays.

**Without the cable:** turn on **Wi-Fi connection** in the iPad app, press **Pair** on the laptop, tap **Pair a laptop** on the iPad, then type its 6-digit code on the laptop. You only do this once.

**iPad control:** choose **iPad control** on the laptop, press **Pair an iPad**, then tap your laptop's name in Settings > Bluetooth on the iPad. After that, press **Turn on** and push the pointer into the edge of the screen to cross over. **Super+Shift+Esc** always brings it back to the laptop.

**Language:** both follow the language of the system, Indonesian when that is set and English for everything else. After changing it in Ubuntu, log out and in again. On the iPad, the app can also have a language of its own, in its page in Settings, when the iPad has more than one language.

If something does not work, `blood-display doctor` checks your laptop without changing anything. Changes in each version are in the [changelog](CHANGELOG.md).

## Status and limits

Blood Display is still experimental.

| Part | Tried on |
|---|---|
| Extra screen over the cable | a real iPad |
| iPad control through Bluetooth | a real iPad; its pointer speed setting only in simulation |
| Wi-Fi, touch and iPad keyboard | the iPad simulator and a simulated iPad, not yet a real iPad |

- GNOME on Wayland only. KDE, X11 and other distributions are not supported yet.
- Apple Pencil pressure and tilt are not used yet: the Pencil works like a mouse.
- The cable connection is not encrypted. The Wi-Fi connection is.

## Building from source

| Folder | Contents |
|---|---|
| [`linux/`](linux/README.md) | the laptop program, written in [Blood](https://github.com/anomalyco/blood) with some C |
| [`ios/`](ios/README.md) | the iPad app, written in Swift |
| [`docs/`](docs/pengembangan.md) | how releases are made, and development notes |

The build and test commands are in each folder's README. Those pages are in Indonesian.

## License

The two folders are separate programs.

- **`linux/`:** [GPL-3.0](linux/LICENSE). Its protocol follows [OpenDisplay](https://github.com/peetzweg/opendisplay); other sources are named in [`linux/README.md`](linux/README.md#lisensi).
- **`ios/`:** no license has been chosen yet, and the GPL-3.0 above does not apply to it.
