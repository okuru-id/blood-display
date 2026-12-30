<p align="center">
  <img src="ios/IpadDisplay/Assets.xcassets/AppIcon.appiconset/ikon.png" width="112" alt="Ikon Blood Display">
</p>

<h1 align="center">Blood Display</h1>

<p align="center"><a href="README.md">English</a> · Bahasa Indonesia</p>

<p align="center">Jadikan iPad atau perangkat Android layar kedua laptop Linux, lewat kabel atau Wi-Fi yang bersandi.</p>

<p align="center">
  <a href="https://github.com/okuru-id/blood-display/releases/latest"><img src="https://img.shields.io/github/v/release/okuru-id/blood-display?label=rilis" alt="Rilis terbaru"></a>
  <a href="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml"><img src="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml/badge.svg?branch=main" alt="Status build dan uji app iPad"></a>
</p>

<p align="center">
  <a href="#memasang">Memasang</a> · <a href="#mulai-memakai">Mulai memakai</a> · <a href="#pemecahan-masalah">Pemecahan masalah</a> · <a href="#status-dan-batasan">Status dan batasan</a> · <a href="#membangun-dari-sumber">Membangun dari sumber</a> · <a href="#lisensi">Lisensi</a>
</p>

![Jendela Blood Display di laptop: memilih iPad, tersambung, dan mode Blood control](docs/jendela.png)

<p align="center"><sub>Jendela Blood Display di laptop, dengan nama iPad dan angka contoh.</sub></p>

Blood Display terdiri dari program di laptop dan app di iPad atau perangkat Android. Keduanya tersambung langsung, tanpa server di tengah. Keduanya tersedia dalam bahasa Indonesia dan Inggris, mengikuti bahasa laptop dan perangkat.

## Fitur

- **Layar tambahan.** iPad menjadi layar kedua GNOME, di resolusi penuh iPad dengan sasaran 60 gambar per detik.
- **Kabel atau Wi-Fi.** Wi-Fi dipasangkan sekali dengan kode 6 angka, lalu semuanya bersandi (TLS 1.3). Saat kabel dicabut, gambar pindah ke Wi-Fi tanpa memindahkan jendela.
- **Sentuhan dan keyboard iPad.** Ketuk, seret, cubit, dan scroll di iPad, dan mengetik dengan keyboard yang terpasang di sana.
- **Blood control.** Kursor dan keyboard laptop menyeberang ke iPad lewat Bluetooth, tanpa app di iPad.
- **Encoder kartu grafis.** Memakai NVENC di kartu NVIDIA, dan x264 di laptop lain.

## Kebutuhan

| | |
|---|---|
| **Laptop** | Ubuntu 26.04 dengan GNOME (Wayland), Intel atau AMD 64-bit |
| **iPad** | iPadOS 17.4 atau lebih baru |
| **Android** | Android 13 atau lebih baru (API 33); kabel USB menyambung lewat `adb`, lihat [Di Android](#di-android) |
| **Akun Apple** | untuk menandatangani app iPad, lihat [Di iPad](#di-ipad) |

## Memasang

### Di laptop

```sh
curl -fsSL https://raw.githubusercontent.com/okuru-id/blood-display/main/install.sh | sh
```

[Skrip itu](install.sh) mengunduh paket `.deb` dari rilis terbaru, mencocokkannya dengan `SHA256SUMS.txt`, lalu memasangnya dengan `apt`. Jalankan lagi untuk memperbarui.

| | |
|---|---|
| `curl` belum ada | `sudo apt install curl` |
| Memasang tanpa skrip | unduh `.deb` dari [Releases](https://github.com/okuru-id/blood-display/releases/latest), lalu `sudo apt install ./blood-display_*_amd64.deb` |
| Menghapus | `sudo apt remove blood-display` |

### Di iPad

App di Releases **belum ditandatangani**, dan iPad menolak app seperti itu. Tandatangani dulu dengan akun Apple milikmu, dengan salah satu cara ini.

#### Cara 1: dari Ubuntu, dengan sertifikat Apple Developer

Yang dibutuhkan: sertifikat development dalam `.p12`, dan profil `.mobileprovision` yang memuat iPad-mu. Keduanya dibuat di [developer.apple.com](https://developer.apple.com/account/resources/) dengan keanggotaan Apple Developer Program.

1. Pasang alatnya, sekali saja, lalu buka terminal baru:

   ```sh
   sudo apt install -y curl usbmuxd pipx
   pipx install pymobiledevice3 && pipx ensurepath
   curl -fsSL -o /tmp/zsign.tgz https://github.com/zhlynn/zsign/releases/download/v1.1.2/zsign-linux-x86_64.tar.gz
   echo "d55e6a8650949a260892a9687ac1dfe4a9c79c2e3ecfe00a0eeb09b7b694282e  /tmp/zsign.tgz" | sha256sum -c - && sudo tar xzf /tmp/zsign.tgz -C /usr/local/bin zsign
   ```

2. Colok iPad, buka kuncinya, dan ketuk **Trust**. Jalankan `pymobiledevice3 amfi reveal-developer-mode`, lalu nyalakan **Developer Mode** di iPad, di Settings > Privacy & Security.

3. Unduh app dari rilis terbaru:

   ```sh
   rilis=https://github.com/okuru-id/blood-display/releases/latest/download
   curl -fsSLO "$rilis/SHA256SUMS.txt"
   ipa=$(sed -n 's/.*  \(.*\.ipa\)$/\1/p' SHA256SUMS.txt)
   curl -fsSLO "$rilis/$ipa" && sha256sum -c --ignore-missing SHA256SUMS.txt
   ```

4. Tanda tangani dan pasang. Isi `-b` dengan App ID di profilmu, dan pakai App ID yang sama setiap kali memperbarui, supaya pemasangan Wi-Fi-nya tidak hilang:

   ```sh
   read -rsp "Password .p12: " password
   zsign -k sertifikat.p12 -p "$password" -m profil.mobileprovision -b com.contoh.blooddisplay -o siap.ipa "$ipa"
   pymobiledevice3 apps install --developer siap.ipa
   ```

#### Cara 2: dari Mac, dengan akun Apple gratis

1. Unduh repo ini, lalu buka `ios/IpadDisplay.xcodeproj` di Xcode 16 atau lebih baru.
2. Di target **IpadDisplay** > **Signing & Capabilities**, centang **Automatically manage signing**, pilih **Team** milikmu, dan ganti **Bundle Identifier** dengan nama yang belum dipakai, misalnya `com.namamu.blooddisplay`.
3. Colok iPad, nyalakan **Developer Mode** saat diminta, pilih iPad itu sebagai tujuan, lalu tekan **Run**.
4. Kalau iPad belum memercayai app-nya, buka Settings > General > VPN & Device Management dan percayai akunmu.

Dengan akun gratis, app berhenti bisa dibuka [setelah 7 hari](https://developer.apple.com/support/compare-memberships/). Tekan **Run** lagi untuk memperpanjangnya.

### Di Android

Bangun APK dari sumber ([`android/`](android/README.md)) dan pasang:

```sh
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Lewat kabel, laptop menjangkau app-nya lewat `adb`. Nyalakan **USB debugging** di opsi pengembang Android, colok kabelnya, lalu jalankan `adb devices` sekali: adb di laptop jadi berjalan, dan Android bertanya apakah komputer ini diizinkan. Sesudah itu tekan **Sambungkan** di laptop. Tidak ada `adb forward` yang perlu dijalankan sendiri.

Lewat Wi-Fi sama seperti iPad: nyalakan **Sambungan Wi-Fi** di app, tekan **Pasangkan** di laptop, ketuk **Pasangkan laptop** di Android, lalu ketik kode 6 angkanya di laptop.

## Mulai memakai

1. Buka **Blood Display** di iPad dan di laptop.
2. Colok iPad ke laptop, lalu tekan **Sambungkan** di laptop.
3. Atur letak layarnya di jendela Blood Display atau di Settings > Displays.

**Tanpa kabel:** nyalakan **Sambungan Wi-Fi** di app iPad, tekan **Pasangkan** di laptop, ketuk **Pasangkan laptop** di iPad, lalu ketik kode 6 angkanya di laptop. Cukup sekali.

**Blood control:** pilih **Blood control** di laptop, tekan **Pasangkan iPad**, lalu ketuk nama laptopmu di Settings > Bluetooth di iPad. Setelah itu tekan **Nyalakan** dan dorong kursor ke tepi layar untuk menyeberang. **Super+Shift+Esc** selalu mengembalikannya ke laptop.

**Bahasa:** keduanya mengikuti bahasa sistem, Indonesia kalau itu yang dipilih dan Inggris untuk bahasa lainnya. Sesudah menggantinya di Ubuntu, keluar dari sesi lalu masuk lagi. Di iPad, app ini juga bisa diberi bahasa sendiri, di halamannya di Settings, kalau iPad-nya memakai lebih dari satu bahasa.

Kalau ada yang tidak jalan, `blood-display doctor` memeriksa laptopmu tanpa mengubah apa pun. Penjelasan lengkapnya di [`linux/README.md`](linux/README.md), dan perubahan tiap versi di [CHANGELOG.id.md](CHANGELOG.id.md).

## Pemecahan masalah

### Wi-Fi sempat tersambung lalu terputus (bug TDLS di sebagian driver Wi-Fi)

Di sebagian driver Wi-Fi Linux (misalnya `rtw89_8852be`), TDLS (Tunneled Direct Link Setup) bisa gagal memasang kuncinya tapi meninggalkan entri `TDLS peer: yes` yang nyangkut. Perangkat tetap terlihat di Blood Display (karena pencarian lewat multicast melalui access point), tetapi trafik langsung antara laptop dan perangkat terhenti.

1. Cari nama antarmuka Wi-Fi dengan `iw dev` (ganti `<iface>` di bawah dengan nama itu).

2. Periksa entri TDLS yang nyangkut dan error kunci di log:

   ```sh
   iw dev <iface> station dump | grep -E "Station|TDLS|tx failed"
   journalctl -b -u wpa_supplicant | grep TDLS
   ```

   Tandanya adalah `TDLS peer: yes` dengan `tx failed` yang terus naik dan `Failed to set TPK to the driver` di log.

3. Matikan TDLS lalu lakukan *reassociate* untuk membersihkan entri yang nyangkut:

   ```sh
   sudo wpa_cli -i <iface> set tdls_disabled 1
   sudo wpa_cli -i <iface> reassociate
   ```

   Tunggu beberapa detik, lalu jalankan lagi `iw dev <iface> station dump | grep -E "Station|TDLS"`. Seharusnya hanya tersisa access point (`TDLS peer: no`). Kalau sambungan masih gagal, matikan lalu nyalakan Wi-Fi di ponsel atau tablet untuk membersihkan sesi TDLS di sisi perangkat.

4. Supaya tetap mati setelah putus-sambung atau reboot, tambahkan skrip dispatcher NetworkManager:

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

## Status dan batasan

Blood Display masih eksperimen.

| Bagian | Sudah dicoba di |
|---|---|
| Layar tambahan lewat kabel | iPad sungguhan; emulator Android lewat `adb` |
| Blood control lewat Bluetooth | iPad sungguhan; pengaturan kecepatan kursornya baru di simulasi |
| Gambar dan kursor lewat Wi-Fi | iPad sungguhan dan perangkat Android sungguhan |
| Mencabut kabel dan melanjutkan lewat Wi-Fi | iPad dan Android tiruan, dan emulator Android |
| Sentuhan dan keyboard iPad | simulator iPad dan iPad tiruan, belum di iPad sungguhan |
| App Android (kabel, sentuhan) | emulator Android, belum di perangkat Android sungguhan |

- Hanya untuk GNOME di Wayland. KDE, X11, dan distro lain belum didukung.
- Tekanan dan kemiringan Apple Pencil belum dipakai: Pencil bekerja seperti mouse.
- Sambungan kabel tidak disandi. Sambungan Wi-Fi disandi.

## Membangun dari sumber

| Folder | Isi |
|---|---|
| [`linux/`](linux/README.md) | program laptop, ditulis dalam [Blood](https://github.com/anomalyco/blood) dengan sedikit C |
| [`ios/`](ios/README.md) | app iPad, ditulis dalam Swift |
| [`android/`](android/README.md) | app Android, ditulis dalam Kotlin |
| [`docs/`](docs/pengembangan.md) | cara membuat rilis dan catatan pengembangan |

Perintah build dan ujinya ada di README masing-masing folder.

## Lisensi

Kedua folder adalah program terpisah.

- **`linux/`:** [GPL-3.0](linux/LICENSE). Protokolnya mengikuti [OpenDisplay](https://github.com/peetzweg/opendisplay); sumber lain disebut di [`linux/README.md`](linux/README.md#lisensi).
- **`ios/` dan `android/`:** lisensinya belum dipilih, dan GPL-3.0 di atas tidak berlaku untuknya.
