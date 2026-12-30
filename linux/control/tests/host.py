#!/usr/bin/env python3
"""BlueZ's other half as the iPad: finds, pairs with and uses blood-control through a second adapter,
then prints what Linux's own HID driver makes of the reports. Run as root.

usage: host.py ADAPTER NAME SECONDS [--no-pair]"""
import select, sys, time
import dbus, dbus.service, dbus.mainloop.glib, evdev
from gi.repository import GLib

hci, want, secs = sys.argv[1], sys.argv[2], float(sys.argv[3])
dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
bus = dbus.SystemBus(); T0 = time.monotonic()
BZ, PR = "org.bluez", "org.freedesktop.DBus.Properties"


def say(*a): print(f"[host {time.monotonic() - T0:6.2f}]", *a, flush=True)


class Agent(dbus.service.Object):
    @dbus.service.method("org.bluez.Agent1", in_signature="ou")
    def RequestConfirmation(self, dev, key): say(f"code {int(key):06d}")
    @dbus.service.method("org.bluez.Agent1", in_signature="o")
    def RequestAuthorization(self, dev): say("authorise")
    @dbus.service.method("org.bluez.Agent1", in_signature="os")
    def AuthorizeService(self, dev, uuid): pass
    @dbus.service.method("org.bluez.Agent1")
    def Cancel(self): say("pairing cancelled")


def objs(): return dbus.Interface(bus.get_object(BZ, "/"), "org.freedesktop.DBus.ObjectManager").GetManagedObjects()


agent = Agent(bus, "/host/agent")
am = dbus.Interface(bus.get_object(BZ, "/org/bluez"), "org.bluez.AgentManager1")
am.RegisterAgent("/host/agent", "KeyboardDisplay")
ad = bus.get_object(BZ, f"/org/bluez/{hci}")
A = dbus.Interface(ad, "org.bluez.Adapter1")
ctx = GLib.MainContext.default()


def spin(t):
    end = time.monotonic() + t
    while time.monotonic() < end:
        while ctx.iteration(False): pass
        time.sleep(0.01)


def find():
    for p, i in objs().items():
        d = i.get("org.bluez.Device1")
        if d and str(p).startswith(f"/org/bluez/{hci}/") and str(d.get("Alias")) == want: return p, d
    return None, None


if "--no-pair" not in sys.argv:
    A.SetDiscoveryFilter({"Transport": "le"}); A.StartDiscovery()
    for _ in range(60):
        path, d = find()
        if path: break
        spin(0.2)
    A.StopDiscovery()
    if not path: say("not found"); sys.exit(1)
    say("found", d["Alias"], "appearance", hex(int(d.get("Appearance", 0))), [str(u)[4:8] for u in d.get("UUIDs", [])])
    done = []
    dbus.Interface(bus.get_object(BZ, path), "org.bluez.Device1").Pair(reply_handler=lambda: done.append("paired"), error_handler=lambda e: done.append(str(e)), timeout=40)
    while not done: spin(0.1)
    say(done[0])
    dbus.Interface(bus.get_object(BZ, path), PR).Set("org.bluez.Device1", "Trusted", True)
seen = {}; end = time.monotonic() + secs; sums = {}
E = evdev.ecodes


def flush():
    if sums: say("motion", {k: v for k, v in sums.items()}); sums.clear()


while time.monotonic() < end:
    for p in evdev.list_devices():
        if p in seen: continue
        try: dev = evdev.InputDevice(p)
        except OSError: continue
        if dev.info.bustype != 5: seen_other = dev.close(); continue
        seen[p] = dev; say("input device", dev.name, {E.EV[k]: len(v) for k, v in dev.capabilities().items() if k})
    r = select.select([d.fd for d in seen.values()], [], [], 0.3)[0]
    if not r: flush()
    for p, dev in list(seen.items()):
        if dev.fd not in r: continue
        try: evs = list(dev.read())
        except OSError: say("input device gone", dev.name); del seen[p]; continue
        for e in evs:
            if e.type == E.EV_REL:
                n = E.REL[e.code]; sums[n] = sums.get(n, 0) + e.value; sums["events"] = sums.get("events", 0) + 1
            elif e.type == E.EV_KEY:
                flush(); say("key", E.bytype[e.type].get(e.code), e.value)
    while ctx.iteration(False): pass
flush(); say("end")
