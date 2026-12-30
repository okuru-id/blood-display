# Catatan pengembangan

## Membuat rilis

Mendorong tag versi langsung membangun dan menerbitkan rilis, tanpa draf.

1. Tulis catatan versinya di `CHANGELOG.md` (Inggris) dan `CHANGELOG.id.md` (Indonesia), dan naikkan nomor versinya, menurut [AGENTS.md](../AGENTS.md#menulis-changelog). Agent AI bisa mengerjakan langkah ini sendiri. `scripts/changelog.sh cek` memberi tahu apa yang masih kurang.
2. Dorong ke `main`, lalu dorong tag-nya:

   ```sh
   git fetch origin
   git tag v0.8.0 origin/main
   git push origin v0.8.0
   ```

Catatan di halaman rilis diambil dari kedua changelog itu, dengan bahasa Inggris di atas. Workflow `rilis` memeriksa bahwa tag sama dengan versi di `linux/package.blood` dan commit-nya ada di `main`, membangun dan memasang `.deb` di Ubuntu bersih, mengambil app iPad yang lulus uji untuk kode `ios/` yang sama, lalu menerbitkan semuanya. Kalau build iPad-nya masih jalan, workflow menunggunya.

Rilis baru terlihat sesudah semua langkah lulus. Kalau gagal di tengah:

- **Gangguan sesaat, atau build iPad belum lulus:** buka run-nya di Actions, lalu tekan **Re-run failed jobs**.
- **Kode atau versinya salah:** perbaiki di `main`, lalu pindahkan tag-nya. Ini hanya untuk versi yang belum terbit:

  ```sh
  git fetch origin
  git tag -f v0.8.0 origin/main
  git push -f origin v0.8.0
  ```

Versi yang sudah terbit tidak bisa ditimpa. Naikkan versinya dan pakai tag baru.

**Actions > rilis > Run workflow** menjalankan semuanya kecuali penerbitannya, untuk mencoba tanpa rilis.

## Nama lama

Nama lamanya iPad Display, dan alamat repo lamanya `okuru-id/ipad-display`. GitHub mengalihkan alamat lama ke repo ini selama
tidak ada repo baru yang memakai nama itu, jadi jangan membuatnya lagi.

Yang masih memakai nama lama: folder pengaturan `~/.config/ipad-display`, layanan Bonjour `_ipaddisplay._tcp`, dan nama target di Xcode.
