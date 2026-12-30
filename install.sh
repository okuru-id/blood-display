#!/bin/sh
# Memasang Blood Display di laptop dari rilis terbaru:
#   curl -fsSL https://raw.githubusercontent.com/okuru-id/ipad-display/main/install.sh | sh
# Semuanya di dalam fungsi, supaya unduhan yang terputus di tengah tidak menjalankan apa pun.
set -eu

berhenti() {
    echo "Berhenti: $*" >&2
    exit 1
}

pasang() {
    rilis=https://github.com/okuru-id/ipad-display/releases

    [ "$(uname -s)" = Linux ] || berhenti "program ini untuk laptop Linux. Cara memasang di iPad ada di README."
    versi=$(. /etc/os-release 2>/dev/null && echo "${UBUNTU_CODENAME:-}") || versi=
    [ "$versi" = resolute ] ||
        berhenti "paketnya dibuat untuk Ubuntu 26.04. Untuk sistem lain, bangun dari sumber: lihat linux/README.md di repo."
    [ "$(dpkg --print-architecture)" = amd64 ] || berhenti "paketnya hanya ada untuk amd64 (Intel atau AMD 64-bit)."
    if [ "$(id -u)" = 0 ]; then
        sudo=
    else
        command -v sudo >/dev/null || berhenti "butuh sudo, atau jalankan sebagai root."
        sudo=sudo
    fi

    dir=$(mktemp -d)
    trap 'rm -rf "$dir"' EXIT
    trap 'exit 1' HUP INT TERM
    chmod 755 "$dir" # apt membaca paketnya sebagai pengguna lain
    cd "$dir"

    curl -fsSL --retry 3 -o SHA256SUMS.txt "$rilis/latest/download/SHA256SUMS.txt" ||
        berhenti "rilis terbaru tidak bisa diunduh. Periksa internetmu, atau buka $rilis"
    grep '  blood-display_[0-9A-Za-z.+~-]*_amd64\.deb$' SHA256SUMS.txt >deb.txt && [ "$(wc -l <deb.txt)" -eq 1 ] ||
        berhenti "rilis terbaru tidak berisi tepat satu paket .deb. Buka $rilis"
    deb=$(sed 's/^.*  //' deb.txt)
    echo "Mengunduh $deb"
    curl -fsSL --retry 3 -o "$deb" "$rilis/latest/download/$deb" || berhenti "$deb gagal diunduh."
    sha256sum -c --quiet deb.txt || berhenti "$deb rusak atau tidak sama dengan yang dirilis."

    echo "Memasang dengan apt${sudo:+ (sudo bisa meminta passwordmu)}"
    $sudo apt-get update -q </dev/null
    $sudo apt-get install -y -q "$dir/$deb" </dev/null || berhenti "apt gagal memasang $deb."

    echo
    echo "Selesai. Buka Blood Display dari menu aplikasi."
    echo "Kalau versi lamanya masih jalan, pilih Keluar di ikon tray dulu."
    echo "App iPad-nya dipasang terpisah: https://github.com/okuru-id/ipad-display#di-ipad"
}

pasang
