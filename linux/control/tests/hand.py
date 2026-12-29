#!/usr/bin/env python3
"""A hand on the laptop's mouse and keyboard, through GNOME's own remote control.

usage: hand.py STEP...
  move:DX,DY[,N]   N times that relative motion, 8 ms apart       at:X,Y     put the pointer there
  down:KEY up:KEY tap:KEY   kernel key codes                      btn:CODE:0|1
  scroll:DX,DY     touchpad pixels      wheel:N    notches        where      print the pointer's place
  sh:COMMAND       run it                                          0.5        wait that long"""
import os, sys, time
from gi.repository import Gio, GLib

bus = Gio.bus_get_sync(Gio.BusType.SESSION)
RD, SC = "org.gnome.Mutter.RemoteDesktop", "org.gnome.Mutter.ScreenCast"


def call(name, path, iface, member, args=None):
    return bus.call_sync(name, path, iface, member, args, None, 0, 10000, None).unpack()


s = call(RD, "/org/gnome/Mutter/RemoteDesktop", RD, "CreateSession")[0]
stream = ""
if any(x.startswith("at:") for x in sys.argv):
    sid = call(RD, s, "org.freedesktop.DBus.Properties", "Get", GLib.Variant("(ss)", (RD + ".Session", "SessionId")))[0]
    c = call(SC, "/org/gnome/Mutter/ScreenCast", SC, "CreateSession", GLib.Variant("(a{sv})", ({"remote-desktop-session-id": GLib.Variant("s", sid)},)))[0]
    stream = call(SC, c, SC + ".Session", "RecordMonitor", GLib.Variant("(sa{sv})", ("", {})))[0]
call(RD, s, RD + ".Session", "Start")
time.sleep(1.5)


def do(member, sig, *v): call(RD, s, RD + ".Session", member, GLib.Variant(sig, v))


for step in sys.argv[1:]:
    k, _, v = step.partition(":")
    if k == "move":
        p = [float(x) for x in v.split(",")]
        for _ in range(int(p[2]) if len(p) > 2 else 1):
            do("NotifyPointerMotionRelative", "(dd)", p[0], p[1]); time.sleep(0.008)
    elif k == "at":
        for _ in range(3):
            do("NotifyPointerMotionAbsolute", "(sdd)", stream, *[float(x) for x in v.split(",")]); time.sleep(0.05)
    elif k in ("down", "up"): do("NotifyKeyboardKeycode", "(ub)", int(v), k == "down")
    elif k == "tap": do("NotifyKeyboardKeycode", "(ub)", int(v), True); do("NotifyKeyboardKeycode", "(ub)", int(v), False)
    elif k == "btn": n, d = v.split(":"); do("NotifyPointerButton", "(ib)", int(n), d == "1")
    elif k == "scroll": do("NotifyPointerAxis", "(ddu)", *[float(x) for x in v.split(",")], 4)
    elif k == "wheel": do("NotifyPointerAxisDiscrete", "(ui)", 0, int(v))
    elif k == "where": print("where", call("org.gnome.Shell", "/org/gnome/Shell", "org.gnome.Shell", "Eval", GLib.Variant("(s)", ("global.get_pointer()",))), flush=True)
    elif k == "sh": os.system(v)
    else: time.sleep(float(step))
