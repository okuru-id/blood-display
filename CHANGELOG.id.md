# Catatan perubahan

[English](CHANGELOG.md) · Bahasa Indonesia

Semua perubahan Blood Display yang terasa oleh pemakainya, versi terbaru di atas. Cara menulisnya ada di [AGENTS.md](AGENTS.md#menulis-changelog).

## 0.12.1 (2026-12-30)

Kursor di Android lebih halus, dan mencabut kabel tidak lagi menghentikan gambar. Perbarui program laptop dan app Android bersamaan.

### Perlu dilakukan

- Pasang ulang app Android: lewat kabel, versi ini butuh app 0.2.1, dan app 0.2.1 butuh versi ini di laptop. Pasangan Wi-Fi tetap ada.

### Baru

- Di Android, **Tampilkan angka saat tersambung** kini juga menyebut berapa letak kursor yang datang tiap detik, jeda di antaranya, apakah datangnya lewat UDP, dan seberapa sering kursornya digambar.
- `blood-display run --cable ID` mulai dengan satu perangkat di kabel dan boleh melanjutkan lewat Wi-Fi, seperti yang dilakukan jendela.

### Berubah

- Kendali iPad dari laptop, yang bekerja lewat Bluetooth, kini bernama **Blood control** di jendela dan `blood-control` di terminal.
- `adb forward` tidak perlu lagi dijalankan sendiri untuk Android lewat kabel. Jalankan `adb devices` sekali, supaya adb berjalan.

### Diperbaiki

- Kursor di Android bergerak tanpa menghitung ulang seluruh jendela di setiap langkah, dan radio Wi-Fi Android ditahan bangun selama layar laptop tampil. Keduanya bisa membuatnya patah-patah.
- Lewat Wi-Fi, app Android meratakan gerakan kursor saat jaringan, atau laptop yang sedang menyandi gambar, mengantar letaknya bergerombol. Karena itu kursor mengikuti mouse paling banyak 50 ms lebih lambat, dan lebih cepat dari itu di jaringan yang tenang. Lewat kabel tidak ada yang ditahan.
- Selama layar laptop tampil, Android diminta memakai refresh layar tertinggi. Banyak perangkat menurunkannya saat layarnya tidak disentuh.
- Di Android, setiap gambar kini tampil begitu selesai didekode, tidak menunggu gambar berikutnya.
- Saat kabel dicabut, perangkat yang sudah dipasangkan untuk Wi-Fi melanjutkan lewat Wi-Fi lagi kalau disambungkan dari jendela, dan kembali saat kabel dicolok. Ini berhenti bekerja sejak 0.11.0, dan sekarang berlaku juga untuk Android.
- Dengan beberapa perangkat tersambung, masing-masing kembali sebagai dirinya sendiri: sambungan yang putus tidak lagi berlanjut di iPad atau Android lain.
- Perangkat yang ada di kabel dan di Wi-Fi sekaligus ditampilkan satu kali selama tersambung, jadi **Sambungkan** tidak bisa lagi merebut layar dari dirinya sendiri.

### Keamanan

- Lewat kabel, app Android kini hanya menerima adb. Sebelumnya, app lain di Android yang sama bisa menyambung, menampilkan gambar, dan menerima sentuhan serta ketikan.

### Belum teruji

- Kursor yang diratakan, mencabut kabel, dan sambungan kabel yang baru sudah dicoba di emulator Android dan dengan perangkat tiruan, belum di Android atau iPad sungguhan.

## 0.11.1 (2026-12-30)

### Berubah

- Label dan pesan di halaman **Layar tambahan** kini menyebut **Blood** alih-alih **iPad** untuk bagian yang berlaku bagi perangkat apa pun yang menjalankan Blood Display (tab **Kendali iPad** tetap).

### Diperbaiki

- Ringkasan perangkat tersambung dalam bahasa Inggris kini berbunyi **1 device connected** alih-alih **1 devices connected**.

## 0.11.0 (2026-12-30)

### Baru

- Jendela desktop kini bisa menyambungkan lebih dari satu perangkat iPad atau Android secara bersamaan, dengan tombol **Putuskan** per perangkat dan **Putuskan semua** saat beberapa aktif.
- Tiap perangkat yang tersambung menampilkan status serta angka fps, jeda, dan laju datanya sendiri di barisnya, dan perangkat USB dipilih memakai ID masing-masing agar sambungan kabel dan Wi-Fi tidak saling mengganggu.

### Belum teruji

- Menyambungkan dua atau lebih perangkat sungguhan sekaligus belum dicoba langsung di perangkat fisik.

## 0.10.4 (2026-12-30)

### Diperbaiki

- Saat lebih dari satu perangkat terdeteksi lewat Wi-Fi, urutan daftar kini tetap dan tidak lagi bertukar-tukar setiap kali diperbarui.

## 0.10.3 (2026-12-30)

### Diperbaiki

- Perangkat Android yang tersambung lewat USB kini tetap bisa tersambung meski `usbmuxd` sedang tidak berjalan (bawaan Ubuntu saat tidak ada iPad yang dicolok), bukan gagal atau macet mencoba Wi-Fi.
- Saat memasangkan lewat Wi-Fi, jendela kini memberi tahu bila perangkat tidak bisa dihubungi alih-alih terus macet di **Buka halaman kode di perangkat**.

## 0.10.2 (2026-12-30)

### Diperbaiki

- Perangkat Android yang tersambung lewat USB kini tetap tampil dan bisa tersambung meski port 9000 sedang dipakai program lain, dengan memakai ulang forward yang sudah ada atau memilih port lokal yang kosong.
- Perangkat Android (seperti ponsel Samsung) kini muncul lewat Wi-Fi, karena pencarian memakai pertanyaan multicast standar dan mengabaikan pertanyaan yang memantul kembali.

## 0.10.1 (2026-12-30)

### Diperbaiki

- **Deteksi Android:** laptop sekarang menemukan perangkat Android di jaringan seandal iPad. Ia bertanya dari port mDNS yang dijawab Android, dan tidak lagi berhenti mencari begitu iPad menjawab lebih dulu.

## 0.10.0 (2026-12-30)

App Android bergabung dengan app iPad.

### Baru

- **App Android:** ponsel atau tablet Android sekarang bisa jadi layar kedua laptop, lewat kabel (adb forward) atau Wi-Fi yang bersandi. Pasang dengan `adb install`, lalu tekan **Sambungkan** di laptop.
- **Laptop kini menemukan Android juga:** daftar di jendela, `blood-display list`, dan `doctor` sekarang menampilkan perangkat Android di kabel dan di jaringan, di samping iPad.

### Belum teruji

- App Android baru dicoba di emulator dengan laptop tiruan (kabel, video, sentuhan). Pemasangan Wi-Fi dan jalur kursor Android punya uji unit, tetapi belum dijalankan di perangkat Android sungguhan.

## 0.9.0 (2026-12-30)

Blood Display dalam bahasa Inggris dan Indonesia.

### Perlu dilakukan

- Pasang ulang app iPad, karena teks Inggrisnya butuh app 0.5.0. Pasangan dan pengaturannya tetap ada.

### Baru

- **Dua bahasa:** jendela di laptop, ikon tray dan notifikasinya, serta app iPad sekarang berbahasa Inggris dan Indonesia. Bahasanya mengikuti laptop dan iPad: Indonesia kalau itu yang dipilih, dan Inggris untuk yang lain.

### Belum teruji

- App iPad dalam kedua bahasa baru dicoba di simulator, dan jendela di laptop baru di sesi uji GNOME.

## 0.8.0 (2026-12-30)

Rilis pertama untuk umum.

### Baru

- **Layar tambahan:** iPad jadi layar kedua laptop, lewat kabel atau Wi-Fi yang bersandi. Letak, ketajaman, dan ukuran tampilannya bisa diatur.
- **Wi-Fi:** dipasangkan sekali dengan kode 6 angka. Kalau kabel dicabut, layar pindah ke Wi-Fi dan jendelanya tetap di tempat.
- **Sentuhan dan keyboard iPad:** ketuk, seret, cubit, scroll, dan mengetik langsung di layar tambahan.
- **Kendali iPad:** kursor dan keyboard laptop menyeberang ke iPad lewat Bluetooth, tanpa memasang app di iPad.
- **Ikon di tray:** menyambungkan, memutuskan, dan berganti mode tanpa membuka jendela.

### Belum teruji

- Wi-Fi, sentuhan, dan keyboard iPad baru dicoba di simulator. Layar lewat kabel dan Kendali iPad sudah dicoba di iPad sungguhan.
