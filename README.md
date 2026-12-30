# Blood Display

iPad sebagai layar kedua laptop Linux, lewat kabel atau Wi-Fi yang bersandi. Masih eksperimen.

## Memasang

### Di laptop

Untuk Ubuntu 26.04 dengan GNOME (Wayland), Intel atau AMD 64-bit:

```sh
curl -fsSL https://raw.githubusercontent.com/okuru-id/ipad-display/main/install.sh | sh
```

[Skrip itu](install.sh) mengunduh paket `.deb` dari rilis terbaru, mencocokkannya dengan `SHA256SUMS.txt`, lalu memasangnya dengan `apt`. Jalankan lagi untuk memperbarui. Menghapusnya: `sudo apt remove blood-display`.

Kalau `curl` belum ada: `sudo apt install curl`. Bisa juga tanpa skrip: unduh `.deb` dari [Releases](https://github.com/okuru-id/ipad-display/releases/latest), lalu `sudo apt install ./blood-display_*_amd64.deb`.

### Di iPad

Butuh iPadOS 17.4 atau lebih baru. App di Releases **belum ditandatangani**, dan iPad menolak app seperti itu. Jadi tandatangani dulu dengan akun Apple milikmu, dengan salah satu cara ini.

#### Dari Ubuntu, dengan sertifikat Apple Developer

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
   rilis=https://github.com/okuru-id/ipad-display/releases/latest/download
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

#### Dari Mac, dengan akun Apple gratis

1. Unduh repo ini, lalu buka `ios/IpadDisplay.xcodeproj` di Xcode 16 atau lebih baru.
2. Di target **IpadDisplay** > **Signing & Capabilities**, centang **Automatically manage signing**, pilih **Team** milikmu, dan ganti **Bundle Identifier** dengan nama yang belum dipakai, misalnya `com.namamu.blooddisplay`.
3. Colok iPad, nyalakan **Developer Mode** saat diminta, pilih iPad itu sebagai tujuan, lalu tekan **Run**.
4. Kalau iPad belum memercayai app-nya, buka Settings > General > VPN & Device Management dan percayai akunmu.

Dengan akun gratis, app berhenti bisa dibuka [setelah 7 hari](https://developer.apple.com/support/compare-memberships/). Tekan **Run** lagi untuk memperpanjangnya.

### Menyambungkan

Buka Blood Display di iPad dan di laptop, colok kabel, lalu tekan **Sambungkan** di laptop. Untuk Wi-Fi, nyalakan dulu di app iPad, lalu **Pasangkan** sekali dengan kode 6 angka. Selengkapnya di [`linux/README.md`](linux/README.md).

## Isi repo

| Folder | Isi | Lisensi |
|---|---|---|
| [`linux/`](linux/README.md) | program di laptop: layar tambahan lewat kabel atau Wi-Fi, dan kendali iPad lewat Bluetooth | GPL-3.0, lihat [`linux/LICENSE`](linux/LICENSE) |
| [`ios/`](ios/README.md) | app iPad: menampilkan layar laptop lewat kabel atau Wi-Fi yang bersandi, dan mengirim sentuhan | belum dipilih |

Kedua folder adalah program terpisah. Lisensi `linux/` tidak berlaku untuk `ios/`.

Nama lamanya iPad Display. Beberapa nama di dalamnya sengaja tetap, supaya iPad yang sudah dipasangkan dan pengaturannya tidak hilang: bundle id app, folder `~/.config/ipad-display`, layanan Bonjour `_ipaddisplay._tcp`, dan nama di sertifikat Wi-Fi.

## Membuat rilis

1. Naikkan versinya: `linux/package.blood`, `linux/gui/package.blood`, dan `linux/packaging/changelog`, atau `MARKETING_VERSION` di proyek `ios/`. Tunggu workflow `ipad` lulus kalau `ios/` berubah.
2. Jalankan **Actions > rilis > Run workflow**, atau `gh workflow run rilis.yml`.
3. Baca drafnya di halaman Releases, lalu tekan **Publish release**. Centang **terbitkan** di langkah 2 kalau tidak perlu melihat drafnya dulu.

Tag rilis mengikuti kedua versi, misalnya `laptop-0.8.0-ipad-0.4.1`. Versi yang sudah terbit tidak bisa ditimpa.
