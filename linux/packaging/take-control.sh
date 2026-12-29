#!/bin/sh
# Replaces control/ by a newer ipad-control source tree. Nothing in control/ is changed here.
# usage: packaging/take-control.sh PATH_TO_IPAD_CONTROL_SOURCE
set -e
src=$(cd "$1" && pwd); cd "$(dirname "$0")/.."
new=$(mktemp -d)/control
mkdir "$new" && cp -r "$src"/*.blood "$src/c" "$src/tests" "$src/packaging/ipad-control.1" "$new/"
chmod +x "$new"/tests/*.sh "$new"/tests/*.py
rm -rf control && mkdir control && cp -r "$new"/. control/ && rm -rf "$new"
