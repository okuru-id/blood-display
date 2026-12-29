#!/bin/sh
# control-window.sh with the fake iPad Display on Wi-Fi and, with PLUGGED=--plugged, on a fake cable.
# A step "sh:echo '{\"do\":\"page\"}' >\$O/orders" gives the iPad an order.
out=$1; here=$(cd "$(dirname "$0")" && pwd)
mkfifo "$out/orders"; ip=$(hostname -I | awk '{print $1}')
python3 -I "$here/fake_pad.py" --out "$out" --socket "$out/u.sock" --bind "$ip" --laptop "$XDG_CONFIG_HOME/ipad-display/wifi/laptop.pem" --code 123456 --seconds 80 $PLUGGED <"$out/orders" >"$out/pad.txt" 2>&1 & f=$!
exec 3>"$out/orders"
printf '#!/bin/sh\n[ "$1" = forget ] || set -- "$@" --usbmuxd "%s/u.sock"\nexec "%s/../ipad-display" "$@"\n' "$out" "$here" >"$out/run"; chmod +x "$out/run"
export IPAD_DISPLAY_BIN=$out/run
sh "$here/control-window.sh" "$@"
pgrep -x ipad-display >/dev/null && echo "SCREEN STILL RUNS" || echo "screen gone"
echo '{"do":"quit"}' >&3; wait $f; cat "$out/pad.txt"
