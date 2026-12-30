#!/bin/sh
# Builds ../blood-display_VERSION_amd64.deb from this source tree.
# Needs: blood 0.0.26 and the -dev packages in README.md, dpkg-dev, clang, lld.
set -e
cd "$(dirname "$0")/.."
version=$(sed -n 's/^ *version: "\(.*\)"/\1/p' package.blood)
arch=$(dpkg --print-architecture)
blood build --release -o blood-display
(cd gui && blood build --release -o blood-display-gui)
(cd control && blood build --release -o blood-control)
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
root=$work/root; doc=$root/usr/share/doc/blood-display
umask 022
mkdir -p "$root/DEBIAN" "$doc" "$work/debian"
install -Dm755 blood-display "$root/usr/bin/blood-display"
install -Dm755 gui/blood-display-gui "$root/usr/bin/blood-display-gui"
install -Dm755 control/blood-control "$root/usr/bin/blood-control"
strip --strip-unneeded "$root"/usr/bin/*
install -Dm644 packaging/desktop/local.blooddisplay.App.desktop "$root/usr/share/applications/local.blooddisplay.App.desktop"
icons=$root/usr/share/icons/hicolor
mkdir -p "$icons/scalable/apps" "$icons/symbolic/apps"
install -m644 packaging/desktop/blood-display.svg packaging/desktop/blood-display-control.svg "$icons/scalable/apps"
install -m644 packaging/desktop/*-symbolic.svg "$icons/symbolic/apps"
install -Dm644 packaging/blood-display.1 "$root/usr/share/man/man1/blood-display.1"
ln -s blood-display.1.gz "$root/usr/share/man/man1/blood-display-gui.1.gz"
install -Dm644 control/blood-control.1 "$root/usr/share/man/man1/blood-control.1"
gzip -9n "$root/usr/share/man/man1/blood-display.1" "$root/usr/share/man/man1/blood-control.1"
install -m644 README.md "$doc/README.md"
install -m644 packaging/copyright "$doc/copyright"
../scripts/changelog.sh debian >"$work/changelog"
gzip -9nc "$work/changelog" >"$doc/changelog.gz"
# The libraries the binary really links, with the versions it needs.
printf 'Source: blood-display\n\nPackage: blood-display\nArchitecture: any\n' >"$work/debian/control"
libs=$(cd "$work" && dpkg-shlibdeps -O "$root"/usr/bin/* | sed -n 's/^shlibs:Depends=//p')
sed -e "s/@VERSION@/$version/" -e "s/@ARCH@/$arch/" -e "s/@LIBS@/$libs/" \
    -e "s/@SIZE@/$(du -sk --apparent-size "$root/usr" | cut -f1)/" packaging/control.in >"$root/DEBIAN/control"
(cd "$root" && find usr -type f -print0 | sort -z | xargs -0 md5sum) >"$root/DEBIAN/md5sums"
out=${1:-..}/blood-display_${version}_$arch.deb
dpkg-deb --root-owner-group -Zxz --build "$root" "$out"
