# Panduan untuk agent AI

Blood Display menjadikan iPad layar kedua laptop Linux. `linux/` berisi program laptop (Blood dan C), `ios/` app iPad (Swift). Baca `linux/README.md` atau `ios/README.md` sebelum mengubah kodenya. Bahasanya:

- `README.md` dan `CHANGELOG.md` berbahasa Inggris dan dilihat orang lebih dulu. `README.id.md` dan `CHANGELOG.id.md` adalah pasangannya dalam bahasa Indonesia. Setiap perubahan masuk ke keduanya dalam commit yang sama.
- Jendela di laptop dan app iPad tampil dalam bahasa Inggris dan Indonesia. Teks baru selalu ditulis dalam keduanya, dengan istilah yang sama di jendela, app, dan README:
  - di `linux/gui/`, keduanya berdampingan: `l.t("Connect", "Sambungkan")`;
  - di `ios/`, kodenya memuat teks Inggris (`Text("Connect")` atau `String(localized: "...")`), dan terjemahannya ada di `Localizable.xcstrings`. `uji/uji_terjemahan.py` gagal kalau ada yang belum diterjemahkan.
- `install.sh`, perintah di terminal, dan pesan antara laptop dan iPad berbahasa Inggris. Dokumentasi lain dan pesan commit berbahasa Indonesia.

Repo ini publik. Jangan menulis nama tim atau perusahaan, ID perangkat, sertifikat, kunci, alamat jaringan, atau data pribadi di berkas, commit, maupun changelog.

## Menulis changelog

Catatan perubahan hanya ditulis di `CHANGELOG.md` (Inggris) dan `CHANGELOG.id.md` (Indonesia). Halaman rilis di GitHub dibuat dari keduanya, dan changelog di paket `.deb` dari yang Inggris. Jangan menyunting `linux/packaging/changelog.lama`; itu arsip sebelum 0.8.0.

Kerjakan ini saat diminta membuat changelog atau menyiapkan versi baru.

### 1. Cari tahu apa yang berubah

```sh
git fetch origin --tags
dulu=$(git tag --merged origin/main --list 'v[0-9]*' --sort=-v:refname | head -1)
git log --no-merges --stat "$dulu"..origin/main
git diff "$dulu"..origin/main -- linux ios install.sh
```

Judul commit hanya petunjuk. Baca diff-nya, lalu tulis apa yang benar-benar berubah bagi pemakai. Perubahan yang dibatalkan lagi sebelum rilis tidak perlu dicatat.

Kalau `$dulu` kosong, belum ada versi yang terbit. Berhenti dan tanyakan ke pemilik repo.

### 2. Pilih nomor versi

Nomornya satu untuk seluruh rilis, juga kalau yang berubah hanya app iPad.

- Ada fitur baru, atau pemakai harus melakukan sesuatu saat memperbarui: naikkan angka tengah (0.8.0 jadi 0.9.0).
- Hanya perbaikan: naikkan angka terakhir (0.8.0 jadi 0.8.1).
- Hanya dokumentasi, uji, atau workflow yang berubah: tidak perlu versi baru. Katakan itu, lalu berhenti.

### 3. Tulis catatannya

Tambahkan bagian baru di atas versi sebelumnya, di kedua berkas. Di `CHANGELOG.id.md`:

```markdown
## 0.9.0 (2027-01-15)

Satu kalimat tentang inti versi ini. Boleh dikosongkan.

### Perlu dilakukan

- Pasang ulang app iPad, karena suaranya butuh app 0.5.0.

### Baru

- Suara laptop bisa diputar di iPad. Pilih **iPad** di pilihan output suara Ubuntu.

### Diperbaiki

- Gambar tidak lagi berhenti beberapa detik saat kabel dicabut.

### Belum teruji

- Suara lewat Wi-Fi baru dicoba di simulator.
```

Pasangannya di `CHANGELOG.md`:

```markdown
## 0.9.0 (2027-01-15)

One sentence on what this version is about. May be left out.

### Action needed

- Reinstall the iPad app, because sound needs app 0.5.0.

### Added

- The laptop's sound can play on the iPad. Choose **iPad** as the sound output in Ubuntu.

### Fixed

- The picture no longer stops for a few seconds when the cable is unplugged.

### Not yet tested

- Sound over Wi-Fi has only been tried in a simulator.
```

Isi contoh di atas karangan. Pakai hanya bagian yang ada isinya, dengan nama persis dan urutan ini:

| Inggris | Indonesia | Isi |
|---|---|---|
| `Action needed` | `Perlu dilakukan` | yang harus dilakukan pemakai saat memperbarui, termasuk memasang ulang app iPad atau memasangkan ulang |
| `Added` | `Baru` | yang sebelumnya tidak bisa |
| `Changed` | `Berubah` | yang sekarang bekerja dengan cara lain |
| `Fixed` | `Diperbaiki` | masalah yang hilang, disebut dari gejalanya |
| `Removed` | `Dihapus` | yang tidak ada lagi |
| `Security` | `Keamanan` | perbaikan yang menyangkut keamanan |
| `Not yet tested` | `Belum teruji` | yang ikut dirilis tapi belum dicoba di perangkat sungguhan |

Aturannya:

- Kedua bahasa memuat fakta yang sama, dengan versi, tanggal, bagian, urutan, dan jumlah butir yang sama. Terjemahkan maknanya, bukan kata per kata. Kalau keduanya berbeda, periksa lagi diff-nya dan betulkan yang salah; jangan menganggap salah satunya pasti benar.
- Sebut nama tombol seperti di layar dalam bahasa itu: **Connect** di teks Inggris, **Sambungkan** di teks Indonesia.
- Tulis untuk pemakai, bukan pengembang. Sebut apa yang ia lihat atau bisa lakukan, bukan nama berkas, fungsi, atau commit. Sebut perintah dan tombol persis seperti tampil di layar.
- Satu butir satu perubahan, dalam satu baris, paling banyak dua kalimat pendek. Gabungkan beberapa commit untuk hal yang sama.
- Lewatkan perapian kode, uji, workflow, dan dokumentasi, kecuali pemakai merasakannya.
- Jangan menjanjikan yang belum terbukti. Hijau di simulator atau dengan iPad tiruan bukan bukti untuk iPad sungguhan: taruh di `Belum teruji`. Hanya pemilik repo yang bisa mengatakan sesuatu sudah jalan di iPad sungguhan.
- Jangan menulis angka kecepatan atau jeda yang tidak ada hasil ukurnya.
- Jangan mengubah catatan versi yang sudah terbit.

### 4. Naikkan nomor versinya

| Berkas | Yang diganti |
|---|---|
| `linux/package.blood` dan `linux/gui/package.blood` | `version` |
| `linux/src/main.blood` | nomor di baris pertama teks bantuan (`USAGE`) |
| `linux/packaging/blood-display.1` | nomor di baris `.TH` |
| `ios/IpadDisplay.xcodeproj/project.pbxproj` | kedua `MARKETING_VERSION` milik app, hanya kalau app iPad berubah. Yang bernilai 1.0 milik uji, biarkan |

`linux/control/package.blood` punya nomor sendiri. Jangan diubah untuk rilis.

### 5. Periksa

```sh
scripts/changelog.sh cek
scripts/changelog.sh isi 0.9.0
scripts/changelog.sh isi 0.9.0 id
```

Perintah pertama harus menjawab `Siap: ...`. Dua perintah berikutnya menampilkan catatan seperti di halaman rilis: cocokkan tiap butir dengan diff-nya dan dengan bahasa satunya. Pemeriksaan otomatis hanya melihat kerangkanya, bukan artinya.

### 6. Serahkan

Commit dengan judul seperti `Blood Display 0.9.0`. Tunjukkan catatannya, dalam kedua bahasa, ke pemilik repo, dan sebut apa saja yang kamu masukkan ke `Belum teruji`.

**Jangan membuat atau mendorong tag tanpa diminta.** Tag `v0.9.0` langsung menerbitkan rilis untuk semua orang, dan versi yang sudah terbit tidak bisa ditimpa. Kalau pemilik repo memintanya, ikuti [Membuat rilis](docs/pengembangan.md#membuat-rilis).
