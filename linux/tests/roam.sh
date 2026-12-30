#!/bin/sh
# Pairs with the fake Blood Display, streams, and does things to the connection meanwhile.
# PAD_NET=NAME PAD_IP=ADDRESS put the iPad into that network namespace. Inside control/tests/headless.sh:  roam.sh OUT "4 unplug 4 plug 4" ["fake options" [run options...]]
here=$(cd "$(dirname "$0")" && pwd); out=$1; acts=$2; fake=$3; shift 3
export WAYLAND_DISPLAY=wayland-0 GDK_BACKEND=wayland GSK_RENDERER=cairo
in=; [ -n "$PAD_NET" ] && in="nsenter --net=/run/netns/$PAD_NET"
ip=${PAD_IP:-$(hostname -I | awk '{print $1}')}; keys=$XDG_CONFIG_HOME/ipad-display/wifi
mkfifo "$out/orders"
$in python3 -I "$here/fake_pad.py" --out "$out" --socket "$out/u.sock" --bind "$ip" --laptop "$keys/laptop.pem" --code 123456 --seconds 120 $fake <"$out/orders" >"$out/pad.txt" 2>&1 & f=$!
exec 3>"$out/orders"
ask() { echo "{\"do\":\"$1\"}" >&3; }
if [ -z "$UNPAIRED" ]; then
  ask page; sleep 0.5
  { sleep 2; echo 123456; sleep 5; } | "$here/../blood-display" pair --events >"$out/pair.txt" 2>&1 || cat "$out/pair.txt"
fi
"$here/../blood-display" run --events --usbmuxd "$out/u.sock" "$@" >"$out/events.txt" 2>"$out/run.txt" & r=$!
( sleep 3; exec timeout 60 python3 -I "$here/moving.py" >"$out/moving.txt" 2>&1 ) & w=$!
# The pointer goes round on the virtual screen, so the cursor has something to do.
sleep 2
set -- $acts
while [ $# -gt 0 ]; do sleep "$1"; shift; [ $# -gt 0 ] && { ask "$1"; shift; }; done
gdbus call --session -d org.gnome.Shell -o /org/gnome/Shell -m org.freedesktop.DBus.Peer.Ping >/dev/null && echo "GNOME is alive"
kill -0 $r 2>/dev/null && echo "still running" || echo "the command has ended"
kill $r 2>/dev/null; sleep 0.7; ask quit; kill $w 2>/dev/null; wait $f; echo "fake: $?"
grep -v '"ev":"stats"' "$out/events.txt"; grep -v "^new\|^net\|^ipad" "$out/run.txt"; grep -v '^{"frames"' "$out/pad.txt"; tail -1 "$out/pad.txt"
