#!/bin/sh
# Membaca CHANGELOG.md (Inggris) dan CHANGELOG.id.md (Indonesia). Aturan menulisnya di AGENTS.md.
#   scripts/changelog.sh cek             periksa kedua changelog dan nomor versi sebelum rilis
#   scripts/changelog.sh isi 0.8.0 [id]  catatan satu versi, dipakai di halaman rilis
#   scripts/changelog.sh debian          semua versi dalam format Debian, dipakai di paket .deb
set -eu
cd "$(dirname "$0")/.."

gagal() { echo "${GITHUB_ACTIONS:+::error::}$*" >&2; exit 1; }
versi() { sed -n 's/^ *version: "\(.*\)"/\1/p' "$1"; }
app_ipad() { sed -n 's/.*MARKETING_VERSION = \(.*\);.*/\1/p' | head -1; }

isi() {
    awk -v versi="$1" '
        /^## / { di = ($2 == versi); next }
        di { baris[++n] = $0 }
        END {
            while (n && baris[n] == "") n--
            for (i = 1; i <= n && baris[i] == "";) i++
            if (i > n) exit 1
            for (; i <= n; i++) print baris[i]
        }' "CHANGELOG${2:+.$2}.md"
}

# Kerangka changelog: versi, bagian dalam bahasa Inggris, dan satu "-" per butir.
kerangka() {
    sed -n 's/^\(## .*\)/\1/p; s/^\(### .*\)/\1/p; s/^- .*/-/p' "$1" | sed '
        s/^### Perlu dilakukan$/### Action needed/
        s/^### Baru$/### Added/
        s/^### Berubah$/### Changed/
        s/^### Diperbaiki$/### Fixed/
        s/^### Dihapus$/### Removed/
        s/^### Keamanan$/### Security/
        s/^### Belum teruji$/### Not yet tested/'
}

debian() {
    grep '^## ' CHANGELOG.md | while read -r _ nomor tanggal; do
        printf 'blood-display (%s) resolute; urgency=medium\n\n' "$nomor"
        # Yang dikurung Markdown jadi teks biasa; judul bagian jadi awal butirnya.
        isi "$nomor" | sed -E 's/\*\*//g; s/`//g; s/\[([^]]*)\]\([^)]*\)/\1/g' | awk '
            /^### / { bagian = substr($0, 5); next }
            /^- / { print bagian ": " substr($0, 3); next }
            /./ { print }' | while IFS= read -r butir; do
            printf '%s\n' "$butir" | fold -s -w 74 | sed 's/ *$//; 1s/^/  * /; 2,$s/^/    /'
        done
        printf '\n -- blood-display <noreply@localhost>  %s\n\n' "$(LC_ALL=C date -u -R -d "$(echo "$tanggal" | tr -d '()')")"
    done
    cat linux/packaging/changelog.lama
}

cek() {
    paket=$(versi linux/package.blood)
    jendela=$(versi linux/gui/package.blood)
    [ "$paket" = "$jendela" ] || gagal "Versi belum sama: linux/package.blood $paket, linux/gui/package.blood $jendela."
    grep -q "\"blood-display $paket:" linux/src/main.blood || gagal "Teks bantuan di linux/src/main.blood belum menyebut $paket."
    grep -q "\"blood-display $paket\"" linux/packaging/blood-display.1 || gagal "linux/packaging/blood-display.1 belum menyebut $paket."

    atas=$(sed -n 's/^## //p' CHANGELOG.md | head -1)
    [ "${atas%% *}" = "$paket" ] || gagal "Versi teratas di CHANGELOG.md adalah '$atas', padahal linux/package.blood $paket."
    salah=$(grep '^## ' CHANGELOG.md | grep -vxE '## [0-9]+\.[0-9]+\.[0-9]+ \([0-9]{4}-[0-9]{2}-[0-9]{2}\)' || true)
    [ -z "$salah" ] || gagal "Judul versi harus seperti '## 0.8.0 (2026-12-30)': $salah"
    for berkas in CHANGELOG.md CHANGELOG.id.md; do
        salah=$(kerangka $berkas | grep '^### ' | grep -vxE '### (Action needed|Added|Changed|Fixed|Removed|Security|Not yet tested)' || true)
        [ -z "$salah" ] || gagal "Bagian yang tidak dikenal di $berkas: $salah"
    done
    [ "$(kerangka CHANGELOG.md)" = "$(kerangka CHANGELOG.id.md)" ] ||
        gagal "CHANGELOG.md dan CHANGELOG.id.md tidak sejajar: versi, tanggal, bagian, dan jumlah butirnya harus sama."
    isi "$paket" | grep -q '^- ' || gagal "Catatan $paket di CHANGELOG.md belum berisi butir."

    # App iPad yang berubah harus bernomor baru, supaya orang tahu perlu memasangnya lagi.
    dulu=$(git tag --merged HEAD --list 'v[0-9]*' --sort=-v:refname | grep -vx "v$paket" | head -1 || true)
    proyek=ios/IpadDisplay.xcodeproj/project.pbxproj
    if [ -n "$dulu" ] && ! git diff --quiet "$dulu" -- ios ':(exclude)*.md' ':(exclude)ios/scripts' ':(exclude)ios/blood-core' ':(exclude)ios/uji' ':(exclude)ios/UjiSentuhan'; then
        [ "$(app_ipad <"$proyek")" != "$(git show "$dulu:$proyek" | app_ipad)" ] ||
            gagal "ios/ berubah sejak $dulu, tapi MARKETING_VERSION di $proyek belum dinaikkan."
    fi
    echo "Siap: Blood Display $paket, app iPad $(app_ipad <"$proyek")${dulu:+, sejak $dulu}"
}

case ${1:-} in
    cek) cek ;;
    isi) isi "${2:?nomor versi}" "${3:-}" || gagal "Versi $2 tidak ada di CHANGELOG${3:+.$3}.md." ;;
    debian) debian ;;
    *) sed -n '2,5s/^# \{0,1\}//p' "$0"; exit 2 ;;
esac
