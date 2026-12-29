#!/usr/bin/env python3
"""Drives the window like a person: presses keys through GNOME's own remote control and takes
pictures of the desktop. Needs gnome-shell --unsafe-mode (SHELL_ARGS=--unsafe-mode headless.sh).

usage: window.py OUTDIR STEP...   a step is a key name, a number of seconds, or shot:NAME"""
import os, sys, time
from gi.repository import Gio, GLib

KEYS = {"Tab": 0xFF09, "Return": 0xFF0D, "space": 0x20, "Escape": 0xFF1B, "Down": 0xFF54, "Up": 0xFF52, "Shift": 0xFFE1, "Alt": 0xFFE9, "F4": 0xFFC1}
bus = Gio.bus_get_sync(Gio.BusType.SESSION)


def call(name, path, iface, member, args=None):
    return bus.call_sync(name, path, iface, member, args, None, 0, 10000, None)


RD = "org.gnome.Mutter.RemoteDesktop"
session = call(RD, "/org/gnome/Mutter/RemoteDesktop", RD, "CreateSession").unpack()[0]
call(RD, session, RD + ".Session", "Start")


def key(sym, down):
    call(RD, session, RD + ".Session", "NotifyKeyboardKeysym", GLib.Variant("(ub)", (sym, down)))


for step in sys.argv[2:]:
    if step.startswith("shot:"):
        path = os.path.abspath(f"{sys.argv[1]}/{step[5:]}.png")
        print(step, call("org.gnome.Shell", "/org/gnome/Shell/Screenshot", "org.gnome.Shell.Screenshot", "Screenshot", GLib.Variant("(bbs)", (True, False, path))).unpack())
    elif step == "layout":
        d = call("org.gnome.Mutter.DisplayConfig", "/org/gnome/Mutter/DisplayConfig", "org.gnome.Mutter.DisplayConfig", "GetCurrentState").unpack()
        print("layout", [(l[5][0][0], l[0], l[1], l[2], "primary" if l[4] else "") for l in d[2]])
    elif step in KEYS or "+" in step:
        syms = [KEYS[k] for k in step.split("+")]
        for s in syms:
            key(s, True)
        for s in reversed(syms):
            key(s, False)
        time.sleep(0.15)
    else:
        time.sleep(float(step))
