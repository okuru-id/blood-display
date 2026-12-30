#!/bin/sh
# One session against the fake iPad: session.sh OUTDIR "fake_ipad options" "blood-display options"
# PAD_NET=NAME puts the fake iPad in that network namespace, as if across Wi-Fi.
set -e
here=$(cd "$(dirname "$0")" && pwd)
out=$1; mkdir -p "$out"
sock=$out/usbmuxd.sock; rm -f "$sock"
in=; [ -n "$PAD_NET" ] && in="nsenter --net=/run/netns/$PAD_NET"
$in python3 -I "$here/fake_ipad.py" --socket "$sock" --out "$out" $2 >"$out/fake.txt" 2>&1 & f=$!
sleep 0.4
"$here/../blood-display" run --usbmuxd "$sock" $3 2>"$out/run.txt" || echo "exit $?" >>"$out/run.txt"
wait $f || true
cat "$out/run.txt"; cat "$out/fake.txt"
