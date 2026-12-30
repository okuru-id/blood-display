#!/usr/bin/env bash
# Unduh build terakhir, tanda tangani di laptop ini, lalu pasang ke iPad lewat kabel.
# Pakai: scripts/pasang.sh FOLDER_KUNCI [NOMOR_BUILD]
# Tanpa nomor, dipakai build terakhir yang lulus uji.
# Folder berisi satu .mobileprovision, ditambah .key dengan sertifikat pasangannya (.cer atau
# .pem), atau satu .p12. Kalau dua-duanya ada, .key dipakai karena tidak perlu password.
set -euo pipefail

repo=okuru-id/blood-display
keys=${1:?"Pakai: scripts/pasang.sh FOLDER_KUNCI"}

for tool in gh openssl zsign pymobiledevice3; do
    command -v "$tool" >/dev/null || { echo "Belum terpasang: $tool. Lihat README." >&2; exit 1; }
done

shopt -s nullglob
p12=("$keys"/*.p12)
profile=("$keys"/*.mobileprovision)
[ ${#profile[@]} -eq 1 ] || { echo "Harus ada tepat satu .mobileprovision di $keys" >&2; exit 1; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# Cari .key tanpa password yang cocok dengan salah satu sertifikat, lalu jadikan .p12 sementara.
p12_dari_key() {
    local key cert pub
    for key in "$keys"/*.key; do
        pub=$(openssl pkey -in "$key" -passin pass: -pubout 2>/dev/null) || continue
        for cert in "$keys"/*.cer "$keys"/*.crt "$keys"/*.pem; do
            openssl x509 -in "$cert" -out "$work/cert.pem" 2>/dev/null || continue
            [ "$(openssl x509 -in "$work/cert.pem" -noout -pubkey)" = "$pub" ] || continue
            password=$(openssl rand -hex 16)
            P12_PASSWORD=$password openssl pkcs12 -export -inkey "$key" -passin pass: -in "$work/cert.pem" \
                -out "$work/kunci.p12" -passout env:P12_PASSWORD 2>/dev/null || continue
            echo "Memakai $(basename "$key") dan $(basename "$cert"), tanpa password."
            sign_p12=$work/kunci.p12
            return 0
        done
    done
    return 1
}

cek_password() {
    P12_PASSWORD=$password openssl pkcs12 "$@" -in "$sign_p12" -noout -passin env:P12_PASSWORD 2>/dev/null
}

if ! p12_dari_key; then
    [ ${#p12[@]} -eq 1 ] || { echo "Tidak ada .key yang cocok dengan sertifikat, dan tidak ada tepat satu .p12 di $keys" >&2; exit 1; }
    sign_p12=${p12[0]}
    read -rsp "Password $(basename "$sign_p12"): " password; echo
    # -legacy untuk .p12 dengan enkripsi lama
    cek_password || cek_password -legacy || { echo "Password salah untuk $(basename "$sign_p12")." >&2; exit 1; }
fi

run=${2:-}
[ -n "$run" ] || run=$(gh run list --repo "$repo" --workflow ipad.yml --branch main --status success --limit 1 --json databaseId --jq '.[0].databaseId // empty')
[ -n "$run" ] || { echo "Belum ada build yang berhasil di $repo" >&2; exit 1; }

echo "Mengunduh build $run"
gh run download "$run" --repo "$repo" --name ipad --dir "$work"
(cd "$work" && sha256sum -c SHA256SUMS.txt)

zsign -k "$sign_p12" -p "$password" -m "${profile[0]}" -o "$work/siap.ipa" "$work/IpadDisplay.ipa"
unset password
[ -s "$work/siap.ipa" ] || { echo "Tanda tangan gagal" >&2; exit 1; }

pymobiledevice3 apps install --developer "$work/siap.ipa"
echo "Selesai. Buka Blood Display di iPad."
