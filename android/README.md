# Blood Display (app Android)

App Android untuk menjadikan ponsel/tablet Android layar kedua laptop Linux, pasangan dari program di [`linux/`](../linux/README.md). App ini menampilkan layar laptop lewat kabel (adb forward) atau Wi-Fi (video H.264, penunjuk mouse terpisah, ikut berputar, menyambung ulang sendiri) dan mengirim sentuhan. Protokolnya sama dengan app iPad di [`ios/`](../ios/README.md), dengan dua pengecualian yang dicatat di bawah.

## Pakai

Buka Blood Display di Android, colok kabel USB (dengan USB debugging diizinkan), lalu di laptop:

```bash
adb forward tcp:9000 tcp:9000
```

lalu tekan **Sambungkan** di Blood Display pada laptop. Nyalakan "Tampilkan angka saat tersambung" untuk melihat fps dan jeda di pojok layar. App-nya berbahasa Indonesia atau Inggris, mengikuti bahasa Android.

| Isyarat | Di laptop |
|---|---|
| Ketuk | klik kiri |
| Geser satu jari, atau tekan lalu geser | seret |
| Geser dua jari | scroll |
| Stylus | klik dan seret; tekanan ikut dikirim |
| Ketuk dua jari | klik kanan, kalau program laptop menerimanya |
| Keyboard yang terpasang di Android | mengetik, kalau program laptop menerimanya |

Kalau program laptop menerima multitouch, jari dikirim apa adanya dan isyaratnya ditangani GNOME.

### Wi-Fi

Mati sampai dinyalakan di app. Nyalakan **Sambungan Wi-Fi**, tekan **Pasangkan laptop**, lalu ketik kode 6 angkanya di laptop. Cukup sekali untuk tiap laptop.

- Semua data bersandi (TLS 1.3, dan AES-GCM untuk letak penunjuk lewat UDP). Laptop dan Android saling mengenali dari sertifikat yang dicatat saat dipasangkan.
- Laptop yang belum dipasangkan tidak menerima apa pun selain permintaan memasangkan, dan hanya bisa mencoba selama halaman kodenya terbuka. Satu kode berlaku untuk satu percobaan.
- Skemanya Passkey Entry dari Bluetooth LE Secure Connections, dengan sidik kedua sertifikat sebagai yang diikat. Lihat [`../ios/protokol-wifi.md`](../ios/protokol-wifi.md).

Lewat kabel, app hanya mendengarkan di alamat lokal Android, yang tidak bisa dicapai dari jaringan. Forward adb membuatnya bisa dicapai laptop lewat `127.0.0.1:9000` di komputer yang sama.

## Bedanya dengan app iPad

- **Nama layanannya** `_blooddisplay._tcp`, bukan `_ipaddisplay._tcp`, supaya laptop bisa membedakan keduanya di jaringan yang sama. Isi TXT-nya sama (`v=1`, `id=<32 hex>`).
- **Kursor UDP** disegel dengan AES-256-GCM, bukan ChaCha20-Poly1305, karena Android tidak menyediakan ChaCha20-Poly1305 lewat `javax.crypto` di semua versi. Bentuk luarnya sama persis (penghitung 8 byte big-endian, nonce 12 byte, ciphertext, tag 16 byte); laptop memilih algoritmanya dari `device` di `hello` ("Android" → AES-GCM, "iPad" → ChaCha20-Poly1305).
- **Sertifikatnya** dibuat dengan pembuat X.509 yang sama seperti di iPad (subjek `CN=Blood Display`, kunci P-256), tetapi kuncinya tinggal di AndroidKeyStore. Sidiknya sama-sama SHA-256 atas DER.
- Tidak ada **Pencil**; stylus Android dikirim sebagai pesan `pencil` dengan tekanan, sudut tegak lurus tetap.
- **Tidak ada izin jaringan lokal** seperti iPadOS. Di Android 13+, izin `NEARBY_WIFI_DEVICES` diminta hanya saat Wi-Fi dinyalakan, dan hanya untuk mDNS di beberapa perangkat.

## Build

Butuh JDK 17 dan Android SDK (platform 36, build-tools 36).

```bash
cd android
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew assembleDebug
./gradlew testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Uji unit (`app/src/test/`) menguji protokol, pemasangan, dan penerjemah sentuhan tanpa perangkat. Uji di emulator, dengan laptop tiruan yang mengirim video lewat `adb forward`, belum dijadikan skrip permanen — cara manualnya: pasang APK, jalankan app, buat forward `adb forward tcp:9000 tcp:9000`, lalu hubungkan program laptop atau skrip pengirim H.264 ke port itu.

## Pasang

APK debug dari `./gradlew assembleDebug` bisa dipasang langsung:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Untuk rilis, build `assembleRelease` dan tanda tangani dengan kunci sendiri.

## Isi

| Folder | Isi |
|---|---|
| `app/src/main/java/com/kurob/blooddisplay/` | app dalam Kotlin; bentuk pesannya di `Protokol.kt` |
| `app/src/test/` | uji unit JVM: protokol, pemasangan, sentuhan |

Lisensi belum dipilih.
