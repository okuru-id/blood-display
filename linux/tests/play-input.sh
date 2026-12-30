#!/bin/sh
# Fingers, keys and clicks from the fake iPad, seen by an app: inside control/tests/headless.sh.
# usage: play-input.sh OUT PLAY.jsonl [blood-display options]
here=$(cd "$(dirname "$0")" && pwd); out=$1; play=$2; shift 2
export WAYLAND_DISPLAY=wayland-0 GDK_BACKEND=wayland GSK_RENDERER=cairo
python3 -I "$here/fake_ipad.py" --socket "$out/u.sock" --out "$out" --seconds "${SECS:-14}" --sessions 3 --play "$play" >"$out/screen.txt" 2>&1 & f=$!
sleep 0.5
"$here/../blood-display" run --usbmuxd "$out/u.sock" --position right "$@" >"$out/run.txt" 2>&1 & r=$!
sleep 1.5
# The pointer starts in the corner that opens the overview, so it is moved out of there first.
python3 -I "$here/../control/tests/hand.py" tap:1 0.2 move:20,20,10 0.8 tap:1 0.5
python3 -I "$here/inputs.py" >"$out/app.txt" 2>"$out/app.err" & a=$!
sleep "${LEN:-10}"
[ -n "$KILL" ] && { kill -$KILL $r; sleep 2; }
gdbus call --session -d org.gnome.Shell -o /org/gnome/Shell -m org.freedesktop.DBus.Peer.Ping >/dev/null && echo "GNOME is alive"
kill $r $a $f 2>/dev/null; sleep 1; cat "$out/app.txt"
