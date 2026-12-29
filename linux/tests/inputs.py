#!/usr/bin/env python3
"""A window on the last screen that prints what input reaches an app: touches, pinches, clicks, scrolls, keys."""
import time

import gi
gi.require_version("Gtk", "4.0")
from gi.repository import Gdk, GLib, Gtk

t0 = time.time()


def say(*a): print("%6.2f" % (time.time() - t0), *a, flush=True)


def start(app):
    w = Gtk.ApplicationWindow(application=app, title="inputs")
    box = Gtk.Box(orientation=1); w.set_child(box)
    entry = Gtk.Entry(); box.append(entry); entry.connect("changed", lambda e: say("text", repr(e.get_text())))
    area = Gtk.Box(vexpand=True); box.append(area)
    seen = Gtk.EventControllerLegacy(propagation_phase=Gtk.PropagationPhase.CAPTURE)

    def event(c, _):
        e = c.get_current_event(); kind = e.get_event_type().value_nick
        if kind in ("motion-notify", "enter-notify", "leave-notify", "delete"): return False
        more = ""
        if kind.startswith("key"): more = Gdk.keyval_name(e.get_keyval())
        elif kind.startswith("button"): more = "button %d" % e.get_button()
        elif kind == "scroll": more = "%s stop %s" % ("%.1f,%.1f" % e.get_deltas()[-2:], e.is_stop())
        if kind != "touch-update": say(kind, more, "%.0f,%.0f" % e.get_position()[-2:] if not kind.startswith("key") else "")
        return False
    seen.connect("event", event); w.add_controller(seen)
    z = Gtk.GestureZoom(); z.connect("scale-changed", lambda g, s: say("pinch %.2f" % s)); area.add_controller(z)
    m = Gdk.Display.get_default().get_monitors(); last = m.get_item(m.get_n_items() - 1)
    say("screens", m.get_n_items(), "on", last.get_connector(), last.get_geometry().width, last.get_geometry().height)
    w.fullscreen_on_monitor(last); entry.grab_focus(); w.present()


app = Gtk.Application(application_id="local.inputs"); app.connect("activate", start); app.run([])
