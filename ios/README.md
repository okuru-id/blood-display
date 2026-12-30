# Blood Display (app iPad)

App iPad untuk menjadikan iPad layar kedua Linux, pasangan dari program di [`linux/`](../linux/README.md). App ini menampilkan layar laptop lewat kabel atau Wi-Fi (video H.264, penunjuk mouse terpisah, ikut berputar, menyambung ulang sendiri) dan mengirim sentuhan.

## Pakai

Buka Blood Display di iPad, colok kabel, lalu tekan **Sambungkan** di Blood Display pada laptop. Tutup app OpenDisplay dulu, karena keduanya memakai port yang sama. Nyalakan "Tampilkan angka saat tersambung" untuk melihat fps dan jeda di pojok layar. App-nya berbahasa Indonesia atau Inggris, mengikuti bahasa iPad.

| Isyarat | Di laptop |
|---|---|
| Ketuk | klik kiri |
| Geser satu jari, atau tekan lalu geser | seret |
| Geser dua jari | scroll |
| Pencil | klik dan seret; tekanan dan kemiringan ikut dikirim |
| Ketuk dua jari | klik kanan, kalau program laptop menerimanya |
| Keyboard yang terpasang di iPad | mengetik, kalau program laptop menerimanya |

Kalau program laptop menerima multitouch, jari dikirim apa adanya dan isyaratnya ditangani GNOME.

### Wi-Fi

Mati sampai dinyalakan di app. Nyalakan **Sambungan Wi-Fi**, tekan **Pasangkan laptop**, lalu ketik kode 6 angkanya di laptop. Cukup sekali untuk tiap laptop.

- Semua data bersandi (TLS 1.3, dan ChaCha20-Poly1305 untuk letak penunjuk lewat UDP). Laptop dan iPad saling mengenali dari sertifikat yang dicatat saat dipasangkan.
- Laptop yang belum dipasangkan tidak menerima apa pun selain permintaan memasangkan, dan hanya bisa mencoba selama halaman kodenya terbuka. Satu kode berlaku untuk satu percobaan.
- Skemanya Passkey Entry dari Bluetooth LE Secure Connections, dengan sidik kedua sertifikat sebagai yang diikat. Lihat [`protokol-wifi.md`](protokol-wifi.md).

Lewat kabel, app hanya mendengarkan di alamat lokal iPad, yang tidak bisa dicapai dari jaringan.

## Build

GitHub Actions membuat `IpadDisplay.ipa` tanpa tanda tangan setiap ada perubahan di `main`. Build hanya jalan selama repo ini publik, supaya tidak memotong jatah menit.

Job `uji` menjalankan app di simulator iPad, dengan `uji/uji_simulator.py` sebagai laptop. Skrip itu mengirim video dan kursor, lalu memeriksa warna di tangkapan layar, sambung ulang, data rusak, dan app yang ke belakang layar. `uji/uji_wifi.py` menyambung sebagai laptop asing, laptop dengan kode salah, dan laptop yang terpasang, lalu mencabut "kabel" di tengah pemakaian. `uji/sentuhan/` menguji aturan isyarat, dan `UjiSentuhan/` bersama `uji/uji_sentuhan.py` menyentuh layar simulator lalu memeriksa pesan yang sampai ke laptop. `uji/uji_terjemahan.py` memastikan semua teks ada dalam kedua bahasa, dan `testPasangkan` membuka app dalam tiap bahasa. `uji/*.h264` adalah gambar uji buatan ffmpeg.

## Pasang lewat kabel dari Ubuntu

Bagian ini memasang build terakhir dari `main` dan butuh akun GitHub. Untuk app dari rilis, tanpa akun GitHub, lihat [Memasang di iPad](../README.id.md#di-ipad).

Dengan cara ini app bertanda tangan tidak pernah keluar dari laptop. Sekali saja:

```bash
sudo apt install -y usbmuxd pipx gh
pipx install pymobiledevice3 && pipx ensurepath
curl -fsSL -o /tmp/zsign.tgz https://github.com/zhlynn/zsign/releases/download/v1.1.2/zsign-linux-x86_64.tar.gz
echo "d55e6a8650949a260892a9687ac1dfe4a9c79c2e3ecfe00a0eeb09b7b694282e  /tmp/zsign.tgz" | sha256sum -c - && sudo tar xzf /tmp/zsign.tgz -C /usr/local/bin zsign
gh auth login
~/.local/bin/pymobiledevice3 amfi reveal-developer-mode
```

Buka terminal baru supaya `pymobiledevice3` dikenali, lalu nyalakan Developer Mode di iPad, di Settings > Privacy & Security.

Setiap build baru, dari folder repo ini dan dengan iPad tercolok dan tidak terkunci:

```bash
ios/scripts/pasang.sh ~/folder-kunci
```

Folder itu berisi satu `.mobileprovision`, ditambah `.key` dan sertifikatnya (`.cer` atau `.pem`), atau satu `.p12`. Simpan di luar repo ini. Kalau `.key` ada dan tidak dikunci password, `.p12` tidak dipakai. Kalau tidak, password `.p12` diminta di terminal dan tidak disimpan. App ID di profil harus mencakup `com.kurob.blooddisplay`.

## Pasang lewat tautan (mati)

Workflow juga bisa menandatangani app dan menerbitkannya di rilis `ios`, supaya iPad memasangnya lewat tautan tanpa kabel. Jalur ini mati selama variabel repo `TERBITKAN_RILIS` tidak berisi `ya`.

Jangan nyalakan di repo publik tanpa izin pemilik tim Apple. Profil di dalam app memuat nama tim, sertifikat, dan ID semua perangkat yang terdaftar di profil itu, termasuk milik orang lain, dan siapa pun bisa mengunduhnya.

Yang dibutuhkan kalau dinyalakan: secrets `IOS_P12` dan `IOS_PROFILE` (base64), `IOS_P12_PASSWORD`, dan variabel `TERBITKAN_RILIS`. Tautannya:

```
itms-services://?action=download-manifest&url=https://github.com/okuru-id/blood-display/releases/download/ios/manifest.plist
```

## Membaca crash

```bash
pymobiledevice3 syslog live
pymobiledevice3 crash pull ./crash
```

## Isi

| Folder | Isi |
|---|---|
| `IpadDisplay/` | app dalam Swift; bentuk pesannya di `Protokol.swift` |
| `uji/` | uji di simulator |
| `blood-core/` | percobaan inti protokol dalam Blood; belum dipakai app |
| `scripts/pasang.sh` | unduh, tanda tangani, dan pasang lewat kabel |
| `scripts/tandatangani.sh` | tanda tangan di GitHub untuk pasang lewat tautan |

Lisensi belum dipilih.
