<p align="center">
  <img src="ios/IpadDisplay/Assets.xcassets/AppIcon.appiconset/ikon.png" width="112" alt="Ikon Blood Display">
</p>

<h1 align="center">Blood Display</h1>

<p align="center"><a href="README.md">English</a> · Bahasa Indonesia</p>

<p align="center">Jadikan iPad layar kedua laptop Linux, lewat kabel atau Wi-Fi yang bersandi.</p>

<p align="center">
  <a href="https://github.com/okuru-id/blood-display/releases/latest"><img src="https://img.shields.io/github/v/release/okuru-id/blood-display?label=rilis" alt="Rilis terbaru"></a>
  <a href="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml"><img src="https://github.com/okuru-id/blood-display/actions/workflows/ipad.yml/badge.svg?branch=main" alt="Status build dan uji app iPad"></a>
</p>

<p align="center">
  <a href="#memasang">Memasang</a> · <a href="#mulai-memakai">Mulai memakai</a> · <a href="#status-dan-batasan">Status dan batasan</a> · <a href="#membangun-dari-sumber">Membangun dari sumber</a> · <a href="#lisensi">Lisensi</a>
</p>

![Jendela Blood Display di laptop: memilih iPad, tersambung, dan mode Kendali iPad](docs/jendela.png)

<p align="center"><sub>Jendela Blood Display di laptop, dengan nama iPad dan angka contoh.</sub></p>

Blood Display terdiri dari program di laptop dan app di iPad. Keduanya tersambung langsung, tanpa server di tengah. Keduanya tersedia dalam bahasa Indonesia dan Inggris, mengikuti bahasa laptop dan iPad.

## Fitur

- **Layar tambahan.** iPad menjadi layar kedua GNOME, di resolusi penuh iPad dengan sasaran 60 gambar per detik.
- **Kabel atau Wi-Fi.** Wi-Fi dipasangkan sekali dengan kode 6 angka, lalu semuanya bersandi (TLS 1.3). Saat kabel dicabut, gambar pindah ke Wi-Fi tanpa memindahkan jendela.
- **Sentuhan dan keyboard iPad.** Ketuk, seret, cubit, dan scroll di iPad, dan mengetik dengan keyboard yang terpasang di sana.
- **Kendali iPad.** Kursor dan keyboard laptop menyeberang ke iPad lewat Bluetooth, tanpa app di iPad.
- **Encoder kartu grafis.** Memakai NVENC di kartu NVIDIA, dan x264 di laptop lain.

## Kebutuhan

| | |
|---|---|
| **Laptop** | Ubuntu 26.04 dengan GNOME (Wayland), Intel atau AMD 64-bit |
| **iPad** | iPadOS 17.4 atau lebih baru |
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

## Mulai memakai

1. Buka **Blood Display** di iPad dan di laptop.
2. Colok iPad ke laptop, lalu tekan **Sambungkan** di laptop.
3. Atur letak layarnya di jendela Blood Display atau di Settings > Displays.

**Tanpa kabel:** nyalakan **Sambungan Wi-Fi** di app iPad, tekan **Pasangkan** di laptop, ketuk **Pasangkan laptop** di iPad, lalu ketik kode 6 angkanya di laptop. Cukup sekali.

**Kendali iPad:** pilih **Kendali iPad** di laptop, tekan **Pasangkan iPad**, lalu ketuk nama laptopmu di Settings > Bluetooth di iPad. Setelah itu tekan **Nyalakan** dan dorong kursor ke tepi layar untuk menyeberang. **Super+Shift+Esc** selalu mengembalikannya ke laptop.

**Bahasa:** keduanya mengikuti bahasa sistem, Indonesia kalau itu yang dipilih dan Inggris untuk bahasa lainnya. Sesudah menggantinya di Ubuntu, keluar dari sesi lalu masuk lagi. Di iPad, app ini juga bisa diberi bahasa sendiri, di halamannya di Settings, kalau iPad-nya memakai lebih dari satu bahasa.

Kalau ada yang tidak jalan, `blood-display doctor` memeriksa laptopmu tanpa mengubah apa pun. Penjelasan lengkapnya di [`linux/README.md`](linux/README.md), dan perubahan tiap versi di [CHANGELOG.id.md](CHANGELOG.id.md).

## Status dan batasan

Blood Display masih eksperimen.

| Bagian | Sudah dicoba di |
|---|---|
| Layar tambahan lewat kabel | iPad sungguhan |
| Kendali iPad lewat Bluetooth | iPad sungguhan; pengaturan kecepatan kursornya baru di simulasi |
| Wi-Fi, sentuhan, dan keyboard iPad | simulator iPad dan iPad tiruan, belum di iPad sungguhan |

- Hanya untuk GNOME di Wayland. KDE, X11, dan distro lain belum didukung.
- Tekanan dan kemiringan Apple Pencil belum dipakai: Pencil bekerja seperti mouse.
- Sambungan kabel tidak disandi. Sambungan Wi-Fi disandi.

## Membangun dari sumber

| Folder | Isi |
|---|---|
| [`linux/`](linux/README.md) | program laptop, ditulis dalam [Blood](https://github.com/anomalyco/blood) dengan sedikit C |
| [`ios/`](ios/README.md) | app iPad, ditulis dalam Swift |
| [`docs/`](docs/pengembangan.md) | cara membuat rilis dan catatan pengembangan |

Perintah build dan ujinya ada di README masing-masing folder.

## Lisensi

Kedua folder adalah program terpisah.

- **`linux/`:** [GPL-3.0](linux/LICENSE). Protokolnya mengikuti [OpenDisplay](https://github.com/peetzweg/opendisplay); sumber lain disebut di [`linux/README.md`](linux/README.md#lisensi).
- **`ios/`:** lisensinya belum dipilih, dan GPL-3.0 di atas tidak berlaku untuknya.
