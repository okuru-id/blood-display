#!/bin/sh
# Replaces control/ by a newer ipad-control source tree.
# Note: main.blood, capture.blood, and blood-control.1 in control/ were renamed to blood-control locally;
# re-apply that rename if syncing from an upstream ipad-control tree.
# usage: packaging/take-control.sh PATH_TO_IPAD_CONTROL_SOURCE
set -e
src=$(cd "$1" && pwd); cd "$(dirname "$0")/.."
new=$(mktemp -d)/control
mkdir "$new" && cp -r "$src"/*.blood "$src/c" "$src/tests" "$new/" && cp "$src/packaging/ipad-control.1" "$new/blood-control.1"
chmod +x "$new"/tests/*.sh "$new"/tests/*.py
rm -rf control && mkdir control && cp -r "$new"/. control/ && rm -rf "$new"
