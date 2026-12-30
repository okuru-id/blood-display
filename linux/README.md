# Blood Display (program laptop)

Satu aplikasi, dua cara memakai iPad di samping laptop GNOME:

- **Layar tambahan**: iPad jadi layar kedua, lengkap dengan sentuhan dan keyboard iPad, dengan app **Blood Display** kita (folder `ios/`)
  di iPad, lewat kabel atau Wi-Fi. Perangkat Android bisa juga, dengan app yang sama di folder `android/`, lewat kabel (adb forward) atau Wi-Fi.
- **Blood control**: iPad tetap iPad, dan kursor serta keyboard laptop menyeberang ke sana lewat Bluetooth, tanpa app di iPad.

Programnya ditulis dalam Blood. Masih eksperimen.

Bedanya layar tambahan ini dengan `od-sender`:

- Posisi kursor dikirim terpisah dari video, jadi kursor tetap bergerak walau gambarnya diam.
- Encoding di kartu NVIDIA lewat NVENC (`h264_nvenc`), dengan x264 sebagai cadangan.
- Gambar yang sudah basi tidak diantrekan: yang dikirim selalu gambar terbaru, dengan ketukan tetap 60 Hz.
- Di Wi-Fi, bitrate mengikuti kemampuan jaringan dan kursor lewat UDP.
- Tiap 2 detik ada satu baris waktu per tahap, supaya sumber lambatnya kelihatan.

## Memasang dan menjalankan

Untuk Ubuntu 26.04 dengan GNOME (Wayland):

```sh
sudo apt install ./blood-display_*_amd64.deb
```

Paket ini menggantikan paket `ipad-display` (nama lamanya) dan `ipad-control`; pengaturan dan iPad untuk
**Blood control** tetap ada. App iPad Blood Display adalah app baru, jadi hapus app iPad Display di iPad dan pasangkan Wi-Fi-nya sekali
lagi. Pilih **Keluar** di ikon tray sebelum memperbarui, supaya program lama tidak tertinggal berjalan.

Buka **Blood Display** dari menu aplikasi, lalu tekan **Sambungkan** di iPad yang ketemu, atau pindah ke **Blood control**.
Hanya satu mode yang jalan pada satu waktu. Menutup jendela meninggalkan ikonnya di system tray: dari sana kamu bisa
menyambung, memutus, ganti mode, dan **Keluar**. Di Ubuntu ikon itu tampil lewat ekstensi AppIndicator bawaan. Tanpa tray,
menutup jendela tidak memutus yang sedang jalan, dan aplikasinya berhenti kalau tidak ada yang jalan.

Jendelanya berbahasa Indonesia atau Inggris, mengikuti bahasa Ubuntu. Untuk mencoba yang satunya: `LANGUAGE=en blood-display-gui`
atau `LANGUAGE=id blood-display-gui`, sesudah menekan **Keluar** di ikon tray.

Dari terminal:

```sh
blood-display doctor
blood-display run
```

Tutup `od-sender` dulu, karena app di iPad hanya melayani satu pengirim. Ctrl+C menghentikan program
dan GNOME langsung membuang layarnya. Letak layar diatur dengan `--position left` atau `right`, atau di
Settings > Displays. Menghapusnya:
`sudo apt remove blood-display`.

## Sentuhan, keyboard, dan Pencil di layar tambahan

Dengan app Blood Display di iPad:

- **Jari** bekerja seperti di layar sentuh: ketuk, seret, cubit, tekan lama, dan gestur GNOME. Pilih **Jari di iPad > Seperti
  mouse** (atau `--fingers mouse`) kalau lebih suka satu jari menyeret, dua jari scroll, dan dua jari mengetuk untuk klik kanan.
- **Keyboard yang terpasang di iPad** mengetik di laptop, dengan susunan huruf laptop. Tombol Command menjadi Super.
- **Pencil** menggambar sebagai tombol kiri mouse. Tekanan dan kemiringannya diterima tapi belum dipakai: GNOME tidak punya jalan
  untuk itu tanpa membuka `/dev/uinput`.

App OpenDisplay mengirim satu jari dan scroll saja. Ketikan lewat kabel tidak keluar dari kabel itu, dan tidak pernah dicatat.

Untuk yang mengubah kode: GNOME Shell 50.1 berhenti total (assertion di Mutter) kalau sebuah jari ditekan dua kali tanpa diangkat, atau
saat ditutup selagi ada jari yang tertinggal. Karena itu semua jari lewat `Held` di `src/gnome/input.blood`, dan sinyal berhenti ditangkap
(`c/stop.c`) sampai semuanya dilepas.

## Blood control

Tekan **Pasangkan iPad**, buka **Settings > Bluetooth** di iPad, dan ketuk nama laptopmu. Kode di jendela harus sama dengan kode di
iPad: tekan **Cocok**, lalu **Pair** di iPad. Setelah itu cukup **Nyalakan**, lalu dorong kursor ke tepi layar.

**Super+Shift+Esc** selalu mengembalikan kursor dan keyboard ke laptop. Keduanya juga kembali sendiri kalau iPad hilang, layar
laptop terkunci, atau programnya berhenti. Kalau programnya macet, proses penjaga menghentikannya dalam 4 detik.

**Kecepatan kursor** di jendela berlaku langsung, tanpa sambung ulang. Tracking Speed di iPad ikut berpengaruh; biarkan di
posisi biasanya.

iPad tidak memberi tahu letak kursornya, jadi letaknya dihitung; kadang kursor perlu didorong sedikit lagi untuk kembali. Ctrl jadi
Command di iPad. Ketikan tidak pernah dicatat dan hanya dikirim ke iPad yang dipasangkan, lewat sambungan terenkripsi.
Dari terminal: `blood-control check`, `run`, dan `forget`; lihat `man blood-control`.

## Kabel atau Wi-Fi

Lewat Wi-Fi iPad juga Android perlu dipasangkan sekali. Nyalakan Wi-Fi di app Blood Display, tekan **Pasangkan** di jendela, ketuk **Pasangkan
laptop** di perangkat, lalu ketik kode 6 angka yang tampil di sana. Dari terminal: `blood-display pair`. Melupakan perangkat: **Lupakan** di
jendela, atau `blood-display forget`.

Lewat kabel, Android menyambung lewat adb: laptop bicara langsung ke adb server di `127.0.0.1:5037` dan memasang forward dari port kosong
pilihan adb ke soket app di Android (`localabstract:com.kurob.blooddisplay`, butuh app 0.2.1). Tidak ada `adb forward` manual yang perlu
dijalankan, tapi adb server-nya harus sudah berjalan: `adb devices` sekali menyalakannya.

`run` memakai kabel kalau ada iPad di kabel, dan kalau tidak, mencari iPad yang sudah dipasangkan (Bonjour). Selama memakai
kabel, sambungan Wi-Fi ke iPad yang sama disiapkan di belakang. Jadi kabel boleh dicabut di tengah pemakaian: gambar pindah ke
Wi-Fi, dan pindah balik saat kabel dicolok lagi, tanpa memindahkan jendela. Ini berlaku untuk iPad dan Android, dan juga dari jendela
aplikasi, dengan beberapa perangkat sekaligus: tiap sesi hanya pindah di perangkatnya sendiri, dikenali dari UDID atau nomor seri di kabel
dan dari id app-nya di Wi-Fi.

| Pilihan | Artinya |
|---|---|
| `--usb` | hanya kabel |
| `--cable ID` | mulai di kabel dengan perangkat ini (ID-nya di `blood-display list`; `any` = yang pertama), lalu boleh pindah ke Wi-Fi dan balik. Ini yang dipakai jendela |
| `--wifi` | hanya jaringan, walau kabel terpasang |
| `--ipad NAMA` | iPad yang mana, kalau ada beberapa |
| `--host ALAMAT` | alamat IPv4 iPad, tanpa mencari; perlu kalau jaringan memblokir Bonjour. Dengan `:9000` di belakangnya, ke app OpenDisplay |

`blood-display list` menampilkan iPad yang ketemu. Laptop dan iPad harus di jaringan yang sama, dan iPad
harus mengizinkan Blood Display di Settings > Privacy & Security > Local Network.

### Keamanan di Wi-Fi

- Semuanya lewat TLS 1.3 (OpenSSL). Laptop dan iPad masing-masing punya sertifikat buatan sendiri dan hanya mengenali sidik
  (SHA-256) sertifikat yang dipasangkan. Letak kursor lewat UDP disandi sendiri, dengan kunci baru di tiap sambungan.
- Kode 6 angka dibuktikan bit demi bit seperti *passkey entry* di Bluetooth LE, dan mengikat kedua sertifikat. Orang di tengah
  tidak bisa menirunya atau menebaknya belakangan; tiap kode hanya untuk satu percobaan.
- Kunci laptop dan daftar iPad ada di `~/.config/ipad-display/wifi`, yang hanya bisa dibaca olehmu. Program lain yang berjalan
  sebagai penggunamu tetap bisa membacanya, sama seperti kunci SSH.
- iPad yang mengaku sudah dikenal tapi sertifikatnya lain ditolak, sampai kamu melupakannya lalu memasangkannya lagi.
- Kabel tidak disandi.

App OpenDisplay di iPad masih bisa dipakai lewat Wi-Fi, tapi **sambungannya tidak terenkripsi**: siapa pun di jaringan yang sama bisa
melihat gambarnya. Kalau sudah ada iPad yang dipasangkan, OpenDisplay hanya dipakai kalau kamu memilihnya sendiri.

## Membaca baris waktu

```
new 60 fps of 110 from GNOME, beat 16.7/17.4 uneven 2%, repeats 0 | cursor 110/s gap 8.4/16.8/17.0 | ms p50/p95: pace 16.7/17.1 gnome 0.9/1.4 gpu 2.5/4.0 wait ...
```

(Angkanya contoh.) Tiap pasangan adalah nilai tengah dan persentil ke-95, dalam milidetik.

| Kolom | Artinya |
|---|---|
| `new ... of ...` | gambar baru yang dikirim, dari gambar yang dibuat GNOME; GNOME hanya menggambar kalau ada yang berubah |
| `beat ... uneven` | jeda antar gambar yang dikirim, dan berapa persen yang meleset lebih dari 4 ms; targetnya 16.7 |
| `cursor ... gap` | gerakan kursor per detik, dan jeda antar gerakan (tengah, p95, terbesar) |
| `pace` | jeda antar gambar saat GNOME sibuk; 40 ms berarti paling cepat 25 fps |
| `gnome` | GNOME menyalin gambarnya |
| `gpu` | menunggu kartu grafis selesai menggambar |
| `wait` | gambar menunggu giliran; besar berarti kabel atau encoder kewalahan |
| `convert` | membaca gambar dan mengubah RGB ke YUV di CPU |
| `encode` | NVENC atau x264 |
| `send` | sampai usbmuxd mengambil semua byte |

`repeats` adalah gambar diam yang dikirim ulang supaya tajam. `skipped` adalah gambar yang tidak dikirim karena
sudah ada yang lebih baru; GNOME menggambar dua kali lebih sering dari video, jadi separuhnya wajar. `lost` adalah
gambar yang diganti PipeWire sebelum sempat diambil, dan selalu disusul gambar yang lebih baru.

Di Wi-Fi ada baris kedua:

```
net: rtt 6.1 ms (best 2.0)  resent 3  pictures held back 4%  limit 20.0 Mbps  cursor udp
```

`rtt` besar atau `resent` yang terus naik berarti jaringannya yang lambat. `pictures held back` adalah gambar yang harus
menunggu jaringan; `limit` turun kalau itu sering terjadi dan naik lagi pelan-pelan. Kalau semuanya kecil tapi tetap
terasa lambat, sumbernya di tahap lain pada baris di atasnya.

Baris `capture:` menyebut jalur gambarnya. `GPU buffers` berarti GNOME cukup menyalin di kartu grafis.
`shared memory` berarti GNOME menggambar ulang lalu membaca balik tiap gambar, yang jauh lebih lambat dan
menahan seluruh desktop selama itu. Paksa salah satu dengan `--capture gpu` atau `--capture memory`.

Baris `ipad:` berasal dari app di iPad atau Android; `e2e50` adalah jeda dari layar sampai tampil. Dari Android ada juga `cur`, letak
kursor yang sampai per detik, dan `cur95`, persentil ke-95 jeda antar letaknya, serta `draw`, `held`, dan `miss`, cara app meratakannya: bandingkan dengan `cursor ... gap` di sisi laptop.

## Membangun dari sumber

Butuh Blood 0.0.26 (versinya dikunci di `package.blood`) dan:

```sh
sudo apt install -y clang lld libpipewire-0.3-dev libavcodec-dev libavutil-dev libswscale-dev libssl-dev libadwaita-1-dev libei-dev
blood test
blood build --release -o blood-display
(cd gui && blood test && blood build --release -o blood-display-gui)
(cd control && blood test && blood build --release -o blood-control)
packaging/build-deb.sh        # butuh dpkg-dev
```

## Isi

| Berkas | Isi |
|---|---|
| `src/main.blood` | perintah, `doctor`, sambung ulang |
| `src/session.blood` | satu sesi: gambar, kursor, sentuhan, catatan waktu |
| `src/transport/wire.blood` | protokol OpenDisplay, pesan masukan tambahan, dan PNG kursor |
| `src/gnome/input.blood` | jari, tombol, dan apa yang sedang ditekan iPad |
| `c/stop.c` | sinyal berhenti sebagai pertanyaan, supaya semua tombol sempat dilepas |
| `src/transport/usbmux.blood` | kabel iPad (usbmuxd) |
| `src/transport/adb.blood` | kabel Android (adb server) |
| `src/transport/discover.blood` | mencari iPad di jaringan (mDNS) |
| `src/transport/secure.blood`, `src/transport/pair.blood` | iPad mana yang dikenal, dan pemasangan dengan kode 6 angka |
| `src/spare.blood` | sambungan Wi-Fi yang disiapkan selama memakai kabel |
| `c/tls.c` | shim C: TLS, sertifikat, dan sandi dari OpenSSL |
| `src/transport/net.blood` | bitrate yang mengikuti jaringan, kursor UDP, info Wi-Fi |
| `src/gnome/dbus.blood`, `src/gnome/mutter.blood` | klien D-Bus dan layar virtual GNOME |
| `src/encoder.blood`, `src/gnome/capture.blood`, `src/sys.blood` | FFmpeg, PipeWire, dan libc lewat FFI |
| `c/pw.c` | shim C: PipeWire memakai callback dan fungsi inline di header |
| `c/av.c` | shim C: isi struct FFmpeg yang letaknya berubah antar versi |
| `src/gnome/layout.blood` | letak layar iPad di samping layar lain |
| `gui/` | jendela aplikasi: logika dalam Blood, GTK dan libadwaita lewat FFI, `gui/words.blood` untuk bahasa Inggris dan Indonesia, `gui/c/gui.c` untuk callback, `gui/c/tray.c` untuk ikon tray |
| `control/` | program `blood-control`: Bluetooth lewat BlueZ, tepi layar lewat GNOME, proses penjaga. Berasal dari `ipad-control` lewat `packaging/take-control.sh` (lihat catatan di skrip tersebut) |
| `packaging/` | paket .deb |
| `tests/` | iPad tiruan, sumber gambar GPU tiruan, dan sesi GNOME tanpa layar |

## Yang sudah dan belum diuji

Di laptop dan iPad sungguhan (sampai versi 0.3.0): kabel, Wi-Fi, NVENC, jalur `GPU buffers`, kursor terpisah. Blood control
sebelum 0.5.1: kursornya sampai di iPad, tapi terlalu cepat.

Di Ubuntu 26.04 dengan GNOME Shell 50.1 tanpa layar dan iPad tiruan: gambar, warna, sentuhan, rotasi, ketukan 60 Hz,
mencari iPad di jaringan kedua, jaringan dibatasi 12 Mbps, UDP yang tidak pernah dijawab, sambungan putus lalu kembali,
pindah dari jaringan ke kabel, pasang dan hapus paket, jendela aplikasi, letak layar kiri dan kanan, dan ikon tray. Masukan dari
iPad: beberapa jari, cubit, scroll, klik kanan, dan tombol sampai ke aplikasi GTK, 1.700 pesan acak tidak menjatuhkan GNOME, dan
semuanya dilepas saat sambungan putus atau program dihentikan. Wi-Fi dengan app kita: pemasangan lewat jendela dan terminal, kode
salah, iPad yang berbohong, orang di tengah, sertifikat yang berganti, dilupakan dari kedua sisi, laptop lain yang mengambil alih,
serta kabel dicabut dan dicolok lagi (gambar berhenti 30 sampai 60 ms) atau diam tanpa putus. Untuk
Blood control, dengan BlueZ tiruan: pairing lewat jendela, menyeberang dan kembali, Super+Shift+Esc, iPad hilang, Bluetooth mati,
program macet atau mati, jendela mati, dan pindah antar mode.

Belum: Wi-Fi dengan app Blood Display sungguhan, sentuhan dan keyboard dari iPad sungguhan, jendela dan ikon tray di laptop sungguhan, kecepatan kursor yang baru dan pengaman kursor
dengan iPad dan Bluetooth sungguhan, dan perubahan bitrate di NVENC saat Wi-Fi melambat.

App Android sudah dicoba di emulator dengan laptop tiruan: kabel lewat adb, video H.264, penunjuk, pindah antara kabel dan Wi-Fi, kursor
UDP AES-GCM, dan sentuhan multitouch. Di perangkat Android sungguhan sudah tersambung lewat Wi-Fi, dengan kursor yang patah-patah di
0.11.1; perbaikannya di 0.12.1 belum dicoba di sana. Laptopnya diuji dengan Android tiruan di balik adb server tiruan: pindah dua arah,
dan Android lain di kabel yang tidak boleh ikut terbawa.

## Lisensi

GPL-3.0 (lihat `LICENSE`), karena protokol dan urutan panggilan ke GNOME mengikuti kode
[OpenDisplay](https://github.com/peetzweg/opendisplay), Copyright (c) 2026 Philip Poloczek. Cara jadi keyboard Bluetooth LE
lewat BlueZ dipelajari dari [Pangaea](https://github.com/tawheedmm/pangaea) dan [Side Control](https://github.com/Rakura-cloud/side-control).
