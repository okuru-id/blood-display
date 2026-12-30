# Sambungan Wi-Fi: app iPad 0.4.0 dan program Linux

Versi 1, 30 Desember 2026.
Kabel tidak berubah: 127.0.0.1:9000 di iPad, tanpa TLS dan tanpa pemasangan, tetap cocok dengan Linux 0.6.0.
Bentuk data (panjang 4 byte big-endian, lalu isi) dan semua pesan yang sudah ada juga tidak berubah.

## 1. Menemukan iPad

- Bonjour `_ipaddisplay._tcp`. Port dari SRV; app memakai **9001** kalau kosong, port lain kalau tidak.
- TXT: `v=1`, `id=<32 hex>`: acak, dibuat sekali per pemasangan app. Hanya petunjuk untuk mencari iPad yang
  sama; **bukan bukti identitas**. Buktinya sertifikat (bagian 2).
- iPad hanya mengiklankan diri kalau sakelar Wi-Fi di app hidup dan app sedang tampil.
- `_opensidecar._tcp` milik OpenDisplay tidak dipakai app ini.

## 2. TLS

- **TLS 1.3 saja.** iPad server, laptop klien. Tanpa resumption, tiket, dan early data.
- **Dua-duanya wajib menunjukkan sertifikat** yang ditandatangani sendiri, kunci P-256, dibuat sekali dan
  disimpan. Laptop: `openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 9000 -subj "/CN=Blood Display"`
  atau setaranya, berkas kunci mode 0600.
- Nama, masa berlaku, dan penerbit **tidak** diperiksa. Yang diperiksa hanya **sidik**: SHA-256 dari sertifikat DER.
- Laptop memeriksa sidik iPad sesudah jabat tangan dan **sebelum mengirim apa pun**. Kalau `id`-nya dikenal
  tetapi sidiknya lain: berhenti, jangan pasangkan ulang diam-diam, beri tahu orangnya.

Di OpenSSL: `SSL_CTX_set_min_proto_version(TLS1_3)`, `SSL_CTX_use_certificate`, `SSL_CTX_set_verify(SSL_VERIFY_PEER, cb)`
dengan cb selalu 1, lalu `SSL_get1_peer_certificate` + `X509_digest(EVP_sha256())`.

## 3. Pesan pertama dari iPad

| Sidik laptop | iPad mengirim |
|---|---|
| sudah terpasang | `hello`, lalu semuanya seperti lewat kabel (tambahan di bagian 5) |
| belum, halaman pemasangan terbuka | `{"type":"pairingNeeded","open":true}` |
| belum, halaman tertutup | `{"type":"pairingNeeded","open":false}`, lalu ditutup |

Sebelum terpasang, iPad hanya menerima pesan `pair...`, paling besar 4 KB, dan menutup sesudah 20 detik. Gambar,
kursor, dan masukan tidak pernah dikirim atau diterima di sambungan seperti ini. Tidak ada ping juga.

`open:false` berarti: minta orangnya menekan **Pasangkan laptop** di app iPad.

## 4. Pemasangan dengan kode 6 angka

Skemanya *Passkey Entry* dari Bluetooth LE Secure Connections (Core Spec, Vol 3 Part H 2.3.5.6.3): 20 putaran,
satu bit kode per putaran, masing-masing pihak berjanji (commit) sebelum membuka. Yang diikat bukan kunci ECDH,
melainkan sidik kedua sertifikat, karena kunci sesinya sudah dibuat TLS. Orang di tengah punya sertifikat lain,
jadi harus menebak tiap bit sebelum melihatnya: peluangnya kira-kira 1 banding sejuta per percobaan, dan kodenya
tidak bisa dicoba-coba di luar sambungan.

iPad menampilkan kode; orangnya mengetik di laptop. `kode` = angka 0 sampai 999999; bit ke-i = `(kode >> i) & 1`, i = 0..19.

    janji(peran, i, nonce) = SHA256( "ipad-display pair 1" | 0x00 | peran | i | bit | sidikLaptop | sidikIpad | nonce )

`peran` satu byte: `L` (0x4C) laptop, `P` (0x50) iPad. `i` dan `bit` satu byte. Sidik 32 byte mentah. `nonce` 32 byte
acak baru tiap putaran dan tiap pihak. Teksnya 19 byte ASCII. Semua heksadesimal di JSON huruf kecil.

    L  {"type":"pairStart","v":1,"name":"<nama laptop, sampai 64 huruf>"}
    P  {"type":"pairReady"}
    untuk i = 0..19:
    L  {"type":"pairCommit","i":i,"c":"<janji L>"}
    P  {"type":"pairCommit","i":i,"c":"<janji P>"}
    L  {"type":"pairOpen","i":i,"n":"<nonce L>"}
    P  memeriksa janji L dengan bit miliknya; cocok:
       {"type":"pairOpen","i":i,"n":"<nonce P>"}
    L  memeriksa janji P dengan bit miliknya
    L  simpan sidik iPad, lalu {"type":"pairDone"}
    P  simpan sidik laptop, lalu hello

Salah satu tidak cocok, atau urutannya salah: `{"type":"pairFailed","why":"code"}` (`why` lain: `order`, `closed`,
`many`), lalu tutup.

Aturan yang membuat ini aman, wajib di kedua sisi:

- **Satu kode, satu percobaan.** iPad mengganti kode sesudah setiap `pairStart`, berhasil atau tidak, dan sesudah 5
  kegagalan halamannya ditutup. **Laptop juga tidak boleh memakai kode yang sama dua kali**: sesudah gagal,
  kosongkan kolomnya dan tolak kode yang baru saja dipakai. (Skema ini membocorkan bit yang sudah dibuka, jadi
  kode bekas tidak rahasia lagi.)
- Bandingkan `janji` tanpa pulang lebih awal, dan jangan pernah mengirim `pairOpen` sebelum janji lawan diterima.
- Laptop menolak `pairOpen` dari iPad yang datang sebelum miliknya sendiri dikirim.
- Halaman pemasangan di iPad menutup sendiri sesudah 3 menit.

`pairStart` boleh juga dikirim di sambungan yang sudah dijawab `hello`, misalnya kalau laptop lupa iPad-nya. Halaman
pemasangan tetap harus terbuka.

### Contoh untuk uji

kode 123456, sidikLaptop = 32 x 0x11, sidikIpad = 32 x 0x22, nonce = 32 x 0x33:

    janji(L,  0) = d1f1bfb2701aa6a3de01c207b83267ca049c5c990018813222f31f3b7ecb5377   (bit 0)
    janji(P,  0) = 02e750726c98e365d7c82831e0a33672c5f7f35af7abc67a4bc39886d0c1e96c   (bit 0)
    janji(L,  6) = 4d854d56e5094913df17f3d872351244996468e2a5086258b4d52afb72f97341   (bit 1)
    janji(P, 19) = 1ecc29afe4e7400d696cb8d1c5771dcfc73559f01081d160ed96a931eacc5027   (bit 0)

## 5. Sesudah terpasang

`hello` lewat Wi-Fi membawa tambahan:

    "id": "<sama dengan TXT>", "cursorPort": <port UDP>, "cursorKey": "<base64, 32 byte>"

Lewat kabel `hello` membawa `"id"` saja kalau Wi-Fi hidup, supaya laptop tahu iPad mana yang dicari di jaringan.

### Kursor lewat UDP

Satu datagram per letak kursor: `penghitung (8 byte big-endian) | ChaCha20-Poly1305(isi)`; tag 16 byte di belakang.

- isi = JSON `cursor` yang sama persis seperti lewat TCP.
- nonce = 4 byte nol, lalu penghitung 8 byte. Tanpa AAD. Penghitung mulai dari 1 dan selalu naik.
- Kuncinya `cursorKey`: baru untuk tiap sambungan, dan kunci hanya datang lewat TLS. **Jangan mengirim kursor tanpa
  sandi kalau `cursorKey` ada**, dan jangan memakai `cursorPort` tanpa `cursorKey` di app ini.
- iPad membuang yang tidak bisa dibuka dan yang penghitungnya tidak lebih baru, lalu mengirim `{"type":"cursorAck"}` lewat
  TLS sesudah datagram pertama yang sah. Sebelum itu laptop tetap mengirim lewat TLS juga, seperti sekarang.
- `cursorImg` tetap lewat TLS.

`hello` yang diulang karena iPad diputar membawa kunci dan port yang sama; penghitungnya diteruskan, tidak diulang.

## 6. Pindah antara kabel dan Wi-Fi

App memutar sambungan **terakhir yang mengirim `streamConfig`**, dan menutup yang sebelumnya sesudah mengirim
`{"type":"replaced"}`. Jadi:

1. Selama memakai kabel, laptop boleh menyiapkan sambungan Wi-Fi ke `id` yang sama: TLS, terima `hello`, kirim
   `welcome`, jawab ping, dan **jangan** kirim `streamConfig`. App menganggapnya cadangan dan tidak mengganggu layar.
2. Kabel lepas: kirim `streamConfig` di cadangan itu, lalu gambar kunci. Layar virtualnya jangan dibuang.
3. Kabel kembali: sambungkan kabel, kirim `streamConfig` di sana; app menutup yang Wi-Fi.

App menahan gambar terakhir 4 detik, jadi perpindahan di bawah itu tidak menampilkan halaman utama. Ukuran di `hello`
sama di kedua jalan. Semua jari dilepas sebelum sasaran masukan berganti.

`replaced` dari sambungan yang bukan ditutup laptop itu sendiri berarti laptop **lain** mengambil alih: jangan menyambung
ulang otomatis, supaya dua laptop tidak saling merebut.

Batas diam tetap: app menutup sambungan yang 8 detik tidak mengirim apa pun (jawaban ping cukup).

## 7. Melupakan pasangan

- Dihapus di iPad: sambungannya langsung diputus dengan `{"type":"unpaired"}`, dan berikutnya dijawab `pairingNeeded`. Laptop
  menghapus sidik iPad itu saat menerima salah satunya dari iPad yang sidiknya cocok, dan menawarkan pasangkan ulang.
- Dihapus di laptop: kirim `{"type":"unpair"}` kalau sedang tersambung, lalu hapus. iPad ikut menghapus laptop itu.
- App dihapus dari iPad: daftar laptopnya hilang, jadi sama seperti dihapus di iPad.
