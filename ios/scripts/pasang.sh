#!/usr/bin/env bash
# Unduh build terakhir, tanda tangani di laptop ini, lalu pasang ke iPad lewat kabel.
# Pakai: scripts/pasang.sh FOLDER_KUNCI   (folder berisi satu .p12 dan satu .mobileprovision)
set -euo pipefail

repo=okuru-id/ipad-display
keys=${1:?"Pakai: scripts/pasang.sh FOLDER_KUNCI"}

for tool in gh zsign pymobiledevice3; do
    command -v "$tool" >/dev/null || { echo "Belum terpasang: $tool. Lihat README." >&2; exit 1; }
done

shopt -s nullglob
p12=("$keys"/*.p12)
profile=("$keys"/*.mobileprovision)
[ ${#p12[@]} -eq 1 ] || { echo "Harus ada tepat satu .p12 di $keys" >&2; exit 1; }
[ ${#profile[@]} -eq 1 ] || { echo "Harus ada tepat satu .mobileprovision di $keys" >&2; exit 1; }

run=$(gh run list --repo "$repo" --workflow ipad.yml --branch main --status success --limit 1 --json databaseId --jq '.[0].databaseId // empty')
[ -n "$run" ] || { echo "Belum ada build yang berhasil di $repo" >&2; exit 1; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
echo "Mengunduh build $run"
gh run download "$run" --repo "$repo" --name ipad --dir "$work"
(cd "$work" && sha256sum -c SHA256SUMS.txt)

read -rsp "Password .p12: " password; echo
zsign -k "${p12[0]}" -p "$password" -m "${profile[0]}" -o "$work/siap.ipa" "$work/IpadDisplay.ipa"
unset password
[ -s "$work/siap.ipa" ] || { echo "Tanda tangan gagal" >&2; exit 1; }

pymobiledevice3 apps install --developer "$work/siap.ipa"
echo "Selesai. Buka iPad Display di iPad."
