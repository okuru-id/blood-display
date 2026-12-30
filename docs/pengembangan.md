# Catatan pengembangan

## Membuat rilis

1. Naikkan versinya: `linux/package.blood`, `linux/gui/package.blood`, dan `linux/packaging/changelog`, atau `MARKETING_VERSION` di proyek `ios/`. Tunggu workflow `ipad` lulus kalau `ios/` berubah.
2. Jalankan **Actions > rilis > Run workflow**, atau `gh workflow run rilis.yml`.
3. Baca drafnya di halaman Releases, lalu tekan **Publish release**. Centang **terbitkan** di langkah 2 kalau tidak perlu melihat drafnya dulu.

Tag rilis mengikuti kedua versi, misalnya `laptop-0.8.0-ipad-0.4.1`. Versi yang sudah terbit tidak bisa ditimpa.

## Nama lama

Nama lamanya iPad Display. Yang masih memakai nama itu: repo ini, folder pengaturan `~/.config/ipad-display`, layanan Bonjour `_ipaddisplay._tcp`, dan nama target di Xcode.
