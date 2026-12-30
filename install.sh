#!/bin/sh
# Installs Blood Display on the laptop, from the latest release:
#   curl -fsSL https://raw.githubusercontent.com/okuru-id/blood-display/main/install.sh | sh
# Everything is in a function, so that a download cut off halfway runs nothing.
set -eu

fail() {
    echo "Stopped: $*" >&2
    exit 1
}

install() {
    releases=https://github.com/okuru-id/blood-display/releases

    [ "$(uname -s)" = Linux ] || fail "this program is for Linux laptops. The README says how to install on the iPad."
    codename=$(. /etc/os-release 2>/dev/null && echo "${UBUNTU_CODENAME:-}") || codename=
    [ "$codename" = resolute ] ||
        fail "the package is made for Ubuntu 26.04. On other systems, build from source: see linux/README.md in the repository."
    [ "$(dpkg --print-architecture)" = amd64 ] || fail "the package only exists for amd64 (64-bit Intel or AMD)."
    if [ "$(id -u)" = 0 ]; then
        sudo=
    else
        command -v sudo >/dev/null || fail "sudo is needed, or run this as root."
        sudo=sudo
    fi

    dir=$(mktemp -d)
    trap 'rm -rf "$dir"' EXIT
    trap 'exit 1' HUP INT TERM
    chmod 755 "$dir" # apt reads the package as another user
    cd "$dir"

    curl -fsSL --retry 3 -o SHA256SUMS.txt "$releases/latest/download/SHA256SUMS.txt" ||
        fail "the latest release cannot be downloaded. Check your internet connection, or open $releases"
    grep '  blood-display_[0-9A-Za-z.+~-]*_amd64\.deb$' SHA256SUMS.txt >deb.txt && [ "$(wc -l <deb.txt)" -eq 1 ] ||
        fail "the latest release does not hold exactly one .deb package. Open $releases"
    deb=$(sed 's/^.*  //' deb.txt)
    echo "Downloading $deb"
    curl -fsSL --retry 3 -o "$deb" "$releases/latest/download/$deb" || fail "$deb could not be downloaded."
    sha256sum -c --quiet deb.txt || fail "$deb is damaged or is not the released file."

    echo "Installing with apt${sudo:+ (sudo may ask for your password)}"
    $sudo apt-get update -q </dev/null
    $sudo apt-get install -y -q "$dir/$deb" </dev/null || fail "apt could not install $deb."

    echo
    echo "Done. Open Blood Display from the app menu."
    echo "If an older version is still running, choose Keluar (quit) in its tray icon first."
    echo "The iPad app is installed separately: https://github.com/okuru-id/blood-display#on-the-ipad"
}

install
