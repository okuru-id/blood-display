#!/bin/sh
# session.sh with a window that repaints all the time on the virtual screen
here=$(cd "$(dirname "$0")" && pwd)
( sleep 3; WAYLAND_DISPLAY=wayland-0 GDK_BACKEND=wayland GSK_RENDERER=cairo timeout 12 python3 -I "$here/moving.py" >"$1/moving.txt" 2>&1 ) &
mkdir -p "$1"
"$here/session.sh" "$@"
