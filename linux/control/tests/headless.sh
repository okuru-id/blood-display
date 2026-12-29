#!/bin/sh
# Runs a command inside a throwaway headless GNOME session with a fake BlueZ and iPad.
# usage: headless.sh OUTDIR "fake_bluez options" COMMAND...
set -e
here=$(cd "$(dirname "$0")" && pwd)
OUT=$1; FAKE=$2; shift 2; mkdir -p "$OUT"
XDG_RUNTIME_DIR=$(mktemp -d /tmp/ipad-control.XXXXXX); chmod 700 "$XDG_RUNTIME_DIR"
export OUT FAKE here XDG_RUNTIME_DIR XDG_CONFIG_HOME=$XDG_RUNTIME_DIR/config
export XDG_CURRENT_DESKTOP=GNOME XDG_SESSION_TYPE=wayland LIBGL_ALWAYS_SOFTWARE=1 GSETTINGS_BACKEND=memory
mkdir -p "$XDG_CONFIG_HOME/ipad-control"
printf 'AA:BB:CC:00:11:22\nFake iPad\n' >"$XDG_CONFIG_HOME/ipad-control/ipad"
DBUS_SYSTEM_BUS_ADDRESS=$(dbus-daemon --session --fork --print-address 2>/dev/null); export DBUS_SYSTEM_BUS_ADDRESS
exec dbus-run-session -- sh -c '
  python3 -I "$here/fake_bluez.py" "$OUT/ipad.jsonl" $FAKE >"$OUT/fake.log" 2>&1 & p4=$!
  pipewire >"$OUT/pipewire.log" 2>&1 & p1=$!
  sleep 0.3
  wireplumber >"$OUT/wireplumber.log" 2>&1 & p2=$!
  gnome-shell --headless --wayland --no-x11 --unsafe-mode --virtual-monitor 1920x1080 $SHELL_ARGS >"$OUT/shell.log" 2>&1 & p3=$!
  i=0
  until gdbus call --session -d org.gnome.Mutter.InputCapture -o /org/gnome/Mutter/InputCapture -m org.freedesktop.DBus.Peer.Ping >/dev/null 2>&1; do
    i=$((i+1)); [ $i -gt 60 ] && { echo "GNOME did not start"; tail -20 "$OUT/shell.log"; kill $p1 $p2 $p3 $p4; exit 1; }
    sleep 0.25
  done
  sleep 2
  rc=0; "$@" || rc=$?
  kill $p4 $p3 $p2 $p1 2>/dev/null; wait 2>/dev/null; exit $rc
' sh "$@"
