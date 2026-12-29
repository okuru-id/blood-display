# iPad Display (app iPad)

App iPad untuk menjadikan iPad layar kedua Linux. Versi 0.1.0 baru app kosong: menampilkan ukuran panel, refresh yang terukur, dan catatan, untuk menguji rantai build dan pasang tanpa Mac.

## Build

GitHub Actions membuat `IpadDisplay.ipa` tanpa tanda tangan setiap ada perubahan di `main`. Build hanya jalan selama repo ini publik, supaya tidak memotong jatah menit.

## Pasang lewat tautan, tanpa kabel

Isi secrets sekali saja, dari laptop:

```bash
base64 -w0 FOLDER_KUNCI/NAMA.p12 | gh secret set IOS_P12 -R okuru-id/ipad-display
base64 -w0 FOLDER_KUNCI/NAMA.mobileprovision | gh secret set IOS_PROFILE -R okuru-id/ipad-display
gh secret set IOS_P12_PASSWORD -R okuru-id/ipad-display
gh workflow run ipad.yml -R okuru-id/ipad-display
```

Setelah itu setiap build di `main` ditandatangani dan diterbitkan di rilis `ios`. Buka alamat ini di Safari pada iPad, lalu pilih Install:

```
itms-services://?action=download-manifest&url=https://github.com/okuru-id/ipad-display/releases/download/ios/manifest.plist
```

Hanya iPad yang terdaftar di profil yang bisa memasangnya, dan Developer Mode harus menyala (Settings > Privacy & Security).

Rilis itu publik. Profil di dalam app memuat nama dan ID tim Apple serta ID perangkat yang terdaftar, jadi siapa pun yang mengunduhnya bisa membacanya. Kunci dan password tidak ikut.

## Pasang lewat kabel dari Ubuntu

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
| `scripts/pasang.sh` | unduh, tanda tangani, dan pasang lewat kabel |
| `scripts/tandatangani.sh` | tanda tangan di GitHub untuk pasang lewat tautan |

Lisensi belum dipilih.
