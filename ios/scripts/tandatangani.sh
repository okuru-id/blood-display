#!/usr/bin/env bash
# Dijalankan di GitHub Actions: tanda tangani IpadDisplay.ipa dan tulis manifest.plist
# supaya iPad di dalam profil bisa memasang lewat tautan. Log Actions di repo publik
# terbaca semua orang, jadi keluaran zsign dan isi profil tidak pernah dicetak.
# Pakai: tandatangani.sh BUILD_IPA FOLDER_HASIL ALAMAT_UNDUH
set -euo pipefail
umask 077

ipa=$1 out=$2 base_url=$3
bundle=com.kurob.blooddisplay
: "${IOS_P12:?}" "${IOS_P12_PASSWORD:?}" "${IOS_PROFILE:?}"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
base64 -d <<<"$IOS_P12" >"$work/cert.p12"
base64 -d <<<"$IOS_PROFILE" >"$work/app.mobileprovision"

openssl smime -inform der -verify -noverify -in "$work/app.mobileprovision" -out "$work/profile.plist" 2>/dev/null ||
    { echo "::error::IOS_PROFILE bukan file .mobileprovision yang sah"; exit 1; }
python3 - "$work/profile.plist" "$bundle" <<'PY'
import datetime, fnmatch, plistlib, sys
profile = plistlib.load(open(sys.argv[1], "rb"))
pattern = profile["Entitlements"]["application-identifier"].split(".", 1)[1]
if not fnmatch.fnmatchcase(sys.argv[2], pattern):
    sys.exit("::error::App ID di profil tidak mencakup " + sys.argv[2])
if profile["ExpirationDate"] < datetime.datetime.now(datetime.timezone.utc).replace(tzinfo=None):
    sys.exit("::error::Profil sudah kedaluwarsa")
PY

mkdir -p "$out"
"${ZSIGN:-zsign}" -q -z 9 -k "$work/cert.p12" -p "$IOS_P12_PASSWORD" -m "$work/app.mobileprovision" \
    -o "$out/IpadDisplay.ipa" "$ipa" >/dev/null 2>&1 && [ -s "$out/IpadDisplay.ipa" ] ||
    { echo "::error::Tanda tangan gagal. Periksa IOS_P12 dan IOS_P12_PASSWORD."; exit 1; }

python3 - "$ipa" "$out/manifest.plist" "$base_url" "$bundle" <<'PY'
import plistlib, sys, zipfile
ipa, manifest, base, bundle = sys.argv[1:]
info = plistlib.loads(zipfile.ZipFile(ipa).read("Payload/IpadDisplay.app/Info.plist"))
plistlib.dump({"items": [{
    "assets": [{"kind": "software-package", "url": base + "/IpadDisplay.ipa"}],
    "metadata": {
        "bundle-identifier": bundle,
        "bundle-version": info["CFBundleShortVersionString"],
        "kind": "software",
        "title": "Blood Display",
    },
}]}, open(manifest, "wb"))
PY
echo "Siap dipasang."
