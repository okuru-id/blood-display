#!/bin/sh
# Runs a command inside a throwaway headless GNOME session (no GPU, no screen needed).
# usage: headless.sh mutter|gnome-shell COMMAND...
set -e
shell=$1; shift
export XDG_RUNTIME_DIR=$(mktemp -d /tmp/blood-display.XXXXXX)
chmod 700 "$XDG_RUNTIME_DIR"
export XDG_CURRENT_DESKTOP=GNOME XDG_SESSION_TYPE=wayland LIBGL_ALWAYS_SOFTWARE=1 GSETTINGS_BACKEND=memory
export SHELL_ARGS SHELL_KIND=$shell LOG=${LOG:-$XDG_RUNTIME_DIR}
# gnome-shell wants a system bus; an empty one of its own keeps the real one out of the test.
DBUS_SYSTEM_BUS_ADDRESS=$(dbus-daemon --session --fork --print-address 2>/dev/null)
export DBUS_SYSTEM_BUS_ADDRESS
exec dbus-run-session -- sh -c '
  pipewire >"$LOG/pipewire.log" 2>&1 & p1=$!
  sleep 0.5
  wireplumber >"$LOG/wireplumber.log" 2>&1 & p2=$!
  if [ "$SHELL_KIND" = gnome-shell ]; then
    gnome-shell $SHELL_ARGS --headless --wayland --no-x11 --virtual-monitor 1920x1080 >"$LOG/shell.log" 2>&1 & p3=$!
  else
    mutter --headless --wayland --no-x11 --virtual-monitor 1920x1080 >"$LOG/shell.log" 2>&1 & p3=$!
  fi
  i=0
  until gdbus call --session -d org.gnome.Mutter.ScreenCast -o /org/gnome/Mutter/ScreenCast -m org.freedesktop.DBus.Peer.Ping >/dev/null 2>&1; do
    i=$((i+1)); [ $i -gt 60 ] && { echo "GNOME did not start"; tail -20 "$LOG/shell.log"; kill $p1 $p2 $p3; exit 1; }
    sleep 0.25
  done
  sleep 1
  rc=0; "$@" || rc=$?
  kill $p3 $p2 $p1 2>/dev/null; wait 2>/dev/null; exit $rc
' sh "$@"
