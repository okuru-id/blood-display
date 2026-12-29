#!/usr/bin/env python3
"""A window that repaints on every frame, full screen on the last monitor.

BUSY=1 scrolls a noisy picture instead, which costs many bits."""
import math, os, sys, cairo, gi
gi.require_version("Gtk", "4.0")
from gi.repository import Gtk, Gdk

n = [0]
noise = None
if os.environ.get("BUSY"):
    side = 256
    noise = cairo.SurfacePattern(cairo.ImageSurface.create_for_data(bytearray(os.urandom(side * side * 4)), cairo.FORMAT_RGB24, side, side))
    noise.set_extend(cairo.EXTEND_REPEAT)
    noise.set_filter(cairo.FILTER_FAST)


def draw(area, cr, w, h):
    n[0] += 1
    cr.set_source_rgb(1, 1, 1)
    cr.paint()
    if noise:
        noise.set_matrix(cairo.Matrix(0.25, 0, 0, 0.25, (n[0] * 5) % 256, (n[0] * 3) % 256))
        cr.set_source(noise)
        cr.rectangle(0, 0, w, h * 0.6)
        cr.fill()
    cr.set_source_rgb(0.1, 0.3, 0.8)
    x = (n[0] * 11) % max(w, 1)
    cr.rectangle(x, h / 3, 160, 160)
    cr.fill()
    cr.set_source_rgb(0, 0, 0)
    cr.set_font_size(40)
    for i in range(6):
        cr.move_to(40, 60 + i * 60)
        cr.show_text(f"frame {n[0]} line {i}")


def start(app):
    win = Gtk.ApplicationWindow(application=app)
    area = Gtk.DrawingArea()
    area.set_draw_func(draw)
    win.set_child(area)
    win.add_tick_callback(lambda *_: (area.queue_draw(), True)[1])
    mons = Gdk.Display.get_default().get_monitors()
    win.fullscreen_on_monitor(mons.get_item(mons.get_n_items() - 1))
    win.present()


app = Gtk.Application(application_id="test.moving")
app.connect("activate", start)
app.run([])
