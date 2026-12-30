# iPad Display

iPad sebagai layar kedua laptop Linux.

| Folder | Isi | Lisensi |
|---|---|---|
| [`linux/`](linux/README.md) | program di laptop: layar tambahan lewat kabel atau Wi-Fi, dan kendali iPad lewat Bluetooth | GPL-3.0, lihat [`linux/LICENSE`](linux/LICENSE) |
| [`ios/`](ios/README.md) | app iPad: menampilkan layar laptop lewat kabel atau Wi-Fi yang bersandi, dan mengirim sentuhan | belum dipilih |

Kedua folder adalah program terpisah. Lisensi `linux/` tidak berlaku untuk `ios/`.

## Unduhan dan rilis

Paket `.deb` dan app iPad (belum ditandatangani) ada di [Releases](https://github.com/okuru-id/ipad-display/releases).

Membuat rilis baru:

1. Naikkan versinya: `linux/package.blood`, `linux/gui/package.blood`, dan `linux/packaging/changelog`, atau `MARKETING_VERSION` di proyek `ios/`. Tunggu workflow `ipad` lulus kalau `ios/` berubah.
2. Jalankan **Actions > rilis > Run workflow**, atau `gh workflow run rilis.yml`.
3. Baca drafnya di halaman Releases, lalu tekan **Publish release**. Centang **terbitkan** di langkah 2 kalau tidak perlu melihat drafnya dulu.

Tag rilis mengikuti kedua versi, misalnya `laptop-0.7.0-ipad-0.4.0`. Versi yang sudah terbit tidak bisa ditimpa.
