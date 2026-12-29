# iPad Display (app iPad)

App iPad untuk menjadikan iPad layar kedua Linux. Versi 0.1.0 baru app kosong: menampilkan ukuran panel, refresh yang terukur, dan catatan, untuk menguji rantai build dan pasang tanpa Mac.

## Build

GitHub Actions membuat `IpadDisplay.ipa` tanpa tanda tangan setiap ada perubahan di `main`. Build hanya jalan selama repo ini publik, supaya tidak memotong jatah menit.

## Pasang dari Ubuntu

Sekali saja:

```bash
sudo apt install -y git g++ make pkg-config libssl-dev usbmuxd pipx gh
pipx install pymobiledevice3 && pipx ensurepath
git clone https://github.com/zhlynn/zsign ~/code/zsign
(cd ~/code/zsign/build/linux && make clean && make)
sudo install "$(find ~/code/zsign -name zsign -type f -perm -u+x | head -1)" /usr/local/bin/zsign
gh auth login
~/.local/bin/pymobiledevice3 amfi reveal-developer-mode
```

Buka terminal baru supaya `pymobiledevice3` dikenali, lalu nyalakan Developer Mode di iPad, di Settings > Privacy & Security.

Setiap build baru, dari folder repo ini dan dengan iPad tercolok dan tidak terkunci:

```bash
ios/scripts/pasang.sh ~/folder-kunci
```

Folder itu berisi satu `.p12` dan satu `.mobileprovision`. Simpan di luar repo ini. Password diminta di terminal dan tidak disimpan. App ID di profil harus mencakup `com.kurob.ipaddisplay`.

## Membaca crash

```bash
pymobiledevice3 syslog live
pymobiledevice3 crash pull ./crash
```

## Isi

| Folder | Isi |
|---|---|
| `IpadDisplay/` | app dalam Swift |
| `blood-core/` | percobaan inti protokol dalam Blood; belum dipakai app |
| `scripts/pasang.sh` | unduh, tanda tangani, dan pasang |

Lisensi belum dipilih.
