# Panduan untuk agent AI

Blood Display menjadikan iPad layar kedua laptop Linux. `linux/` berisi program laptop (Blood dan C), `ios/` app iPad (Swift). Baca `linux/README.md` atau `ios/README.md` sebelum mengubah kodenya. Teks untuk pemakai, dokumentasi, dan pesan commit memakai bahasa Indonesia.

Repo ini publik. Jangan menulis nama tim atau perusahaan, ID perangkat, sertifikat, kunci, alamat jaringan, atau data pribadi di berkas, commit, maupun changelog.

## Menulis changelog

Catatan perubahan ditulis sekali saja, di `CHANGELOG.md`. Halaman rilis di GitHub dan changelog di paket `.deb` dibuat dari situ. Jangan menyunting `linux/packaging/changelog.lama`; itu arsip sebelum 0.8.0.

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

Tambahkan bagian baru di atas versi sebelumnya:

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

Isi contoh di atas karangan. Pakai hanya bagian yang ada isinya, dengan nama persis dan urutan ini:

| Bagian | Isi |
|---|---|
| `Perlu dilakukan` | yang harus dilakukan pemakai saat memperbarui, termasuk memasang ulang app iPad atau memasangkan ulang |
| `Baru` | yang sebelumnya tidak bisa |
| `Berubah` | yang sekarang bekerja dengan cara lain |
| `Diperbaiki` | masalah yang hilang, disebut dari gejalanya |
| `Dihapus` | yang tidak ada lagi |
| `Keamanan` | perbaikan yang menyangkut keamanan |
| `Belum teruji` | yang ikut dirilis tapi belum dicoba di perangkat sungguhan |

Aturannya:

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
| `linux/main.blood` | nomor di baris pertama teks bantuan (`USAGE`) |
| `linux/packaging/blood-display.1` | nomor di baris `.TH` |
| `ios/IpadDisplay.xcodeproj/project.pbxproj` | kedua `MARKETING_VERSION` milik app, hanya kalau app iPad berubah. Yang bernilai 1.0 milik uji, biarkan |

`linux/control/package.blood` punya nomor sendiri. Jangan diubah untuk rilis.

### 5. Periksa

```sh
scripts/changelog.sh cek
scripts/changelog.sh isi 0.9.0
```

Perintah pertama harus menjawab `Siap: ...`. Perintah kedua menampilkan catatan seperti di halaman rilis: baca sekali lagi dan cocokkan tiap butir dengan diff-nya.

### 6. Serahkan

Commit dengan judul seperti `Blood Display 0.9.0`. Tunjukkan catatannya ke pemilik repo, dan sebut apa saja yang kamu masukkan ke `Belum teruji`.

**Jangan membuat atau mendorong tag tanpa diminta.** Tag `v0.9.0` langsung menerbitkan rilis untuk semua orang, dan versi yang sudah terbit tidak bisa ditimpa. Kalau pemilik repo memintanya, ikuti [Membuat rilis](docs/pengembangan.md#membuat-rilis).
