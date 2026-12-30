#!/bin/sh
# Drives the control page of the window with a fake BlueZ and iPad, inside control/tests/headless.sh.
# usage: control/tests/headless.sh OUT "fake options" tests/control-window.sh OUT paired|new STEP...   (steps of control/tests/hand.py)
here=$(cd "$(dirname "$0")" && pwd); out=$1; kind=$2; shift 2
[ "$kind" = new ] && rm -f "$XDG_CONFIG_HOME/ipad-control/ipad"
export WAYLAND_DISPLAY=wayland-0 GDK_BACKEND=wayland GSK_RENDERER=${GSK_RENDERER:-cairo} IPAD_CONTROL_BIN=${IPAD_CONTROL_BIN:-$here/../control/blood-control}
export IPAD_DISPLAY_BIN=${IPAD_DISPLAY_BIN:-$here/../blood-display} OUT=$out
"${IPAD_GUI:-$here/../gui/blood-display-gui}" 2>"$out/gui.txt" & g=$!; export GUI=$g
sleep 2
# The page switch and the big button, where GNOME centres the window on 1920x1080.
python3 -I "$here/../control/tests/hand.py" "$@"
kill $g 2>/dev/null; sleep 1.5
pgrep -x blood-control >/dev/null && echo "CONTROL STILL RUNS" || echo "control gone"
