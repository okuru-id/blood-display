#!/bin/sh
# control-window.sh, plus a fake iPad with OpenDisplay on a fake cable, for trying both modes in one window.
out=$1; here=$(cd "$(dirname "$0")" && pwd)
python3 -I "$here/fake_ipad.py" --socket "$out/u.sock" --out "$out" --seconds 60 --sessions 6 >"$out/screen.txt" 2>&1 & f=$!
printf '#!/bin/sh\nexec "%s/../ipad-display" "$@" --usbmuxd "%s/u.sock"\n' "$here" "$out" >"$out/run"; chmod +x "$out/run"
export IPAD_DISPLAY_BIN=$out/run
sh "$here/control-window.sh" "$@"
pgrep -x ipad-display >/dev/null && echo "SCREEN STILL RUNS" || echo "screen gone"
kill $f 2>/dev/null; true
