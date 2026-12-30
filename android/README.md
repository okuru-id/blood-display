# Blood Display (app Android)

App Android untuk menjadikan ponsel/tablet Android layar kedua laptop Linux, pasangan dari program di [`linux/`](../linux/README.md). App ini menampilkan layar laptop lewat kabel (adb forward) atau Wi-Fi (video H.264, penunjuk mouse terpisah, ikut berputar, menyambung ulang sendiri) dan mengirim sentuhan. Protokolnya sama dengan app iPad di [`ios/`](../ios/README.md), dengan dua pengecualian yang dicatat di bawah.

## Pakai

Buka Blood Display di Android, colok kabel USB (dengan USB debugging diizinkan), jalankan `adb devices` sekali di laptop supaya adb berjalan, lalu tekan **Sambungkan** di Blood Display pada laptop. Forward-nya dipasang sendiri oleh program laptop.

Nyalakan "Tampilkan angka saat tersambung" untuk melihat fps, jeda, dan kursor di pojok layar. Baris kursornya menyebut berapa letak yang datang tiap detik, jeda antar letak (tengah dan terburuk), dan apakah datangnya lewat UDP. Saat mouse digerakkan terus, jeda terburuk yang jauh di atas 20 ms berarti letaknya datang bergerombol, jadi jaringannya yang tersendat, bukan cara app menggambarnya. App-nya berbahasa Indonesia atau Inggris, mengikuti bahasa Android.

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

Lewat kabel, app mendengarkan di soket abstrak `com.kurob.blooddisplay`, bukan di port TCP, dan memeriksa siapa yang menyambung: hanya adb yang dilayani, app lain di Android yang sama ditolak. Yang belum terlindungi adalah arah sebaliknya: selagi app ini tertutup, app lain bisa memakai nama soket itu lebih dulu dan berpura-pura menjadi layar. App ini memberi tahu kalau namanya sudah terpakai.

Selama layar laptop tampil lewat Wi-Fi, app menahan radio Wi-Fi tetap bangun (`WIFI_MODE_FULL_LOW_LATENCY`), supaya letak penunjuk tidak datang bergerombol. Lewat kabel, atau di belakang layar, tidak. Yang masih bergerombol diratakan `PointerSmoother.kt`: tiap letak membawa waktu GNOME menaruhnya di sana (`t`, jam laptop), dan penunjuk diputar ulang menurut jam itu, tertinggal 8 sampai 50 ms menurut keadaan jaringan. Angkanya tampil di baris "digambar": gambar per detik, lama ditahan, dan bagian yang terlewat karena letak berikutnya belum datang.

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

Uji unit (`app/src/test/`) menguji protokol, pemasangan, letak penunjuk, dan penerjemah sentuhan tanpa perangkat. `uji/uji_emulator.py` berperan sebagai laptop terhadap app di emulator: gambar, penunjuk, pindah antara kabel dan Wi-Fi, dan app lain yang mencoba soket kabelnya. Workflow `android` menjalankan keduanya; cara menyiapkan emulatornya ada di [`.github/workflows/android.yml`](../.github/workflows/android.yml). Emulator tidak membuktikan radio Wi-Fi dan dekoder perangkat keras.

APK dari workflow itu ditandatangani dengan kunci sementara mesin GitHub, jadi tidak bisa dipasang di atas APK buatan laptopmu tanpa menghapus app-nya (dan pasangan Wi-Fi-nya) dulu.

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
| `app/src/test/` | uji unit JVM: protokol, pemasangan, letak penunjuk, sentuhan |
| `uji/` | uji di emulator, dengan laptop tiruan |

Lisensi belum dipilih.
