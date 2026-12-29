#!/usr/bin/env python3
"""Stands in for BlueZ and an iPad on a bus of its own, and writes down every report it is sent.

usage: fake_bluez.py OUT [--drop-at S] [--back-at S] [--silent-first]
OUT gets one line per report: time, report id, hex. Commands arrive on standard input."""
import argparse, json, os, sys, time
import dbus, dbus.service, dbus.mainloop.glib
from gi.repository import GLib

a = argparse.ArgumentParser()
a.add_argument("out"); a.add_argument("--drop-at", type=float); a.add_argument("--back-at", type=float)
a.add_argument("--silent-first", action="store_true", help="connect, but ask for reports only after the service is offered again")
a.add_argument("--pair", action="store_true", help="ask to pair with code 482916, and connect only after a yes")
a.add_argument("--off", action="store_true", help="Bluetooth is off")
a = a.parse_args()
dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
bus = dbus.SystemBus()
name = dbus.service.BusName("org.bluez", bus)
out = open(a.out, "w", buffering=1)
T0 = time.monotonic()
HCI, DEV = "/org/bluez/hci0", "/org/bluez/hci0/dev_AA_BB_CC_00_11_22"
ADDR = "AA:BB:CC:00:11:22"
OM, PR = "org.freedesktop.DBus.ObjectManager", "org.freedesktop.DBus.Properties"


def log(kind, **kw):
    out.write(json.dumps({"t": round(time.monotonic() - T0, 4), "ev": kind, **kw}) + "\n")


class Root(dbus.service.Object):
    @dbus.service.method(OM, out_signature="a{oa{sa{sv}}}")
    def GetManagedObjects(self):
        return {
            "/org/bluez": {"org.bluez.AgentManager1": {}},
            HCI: {"org.bluez.Adapter1": {"Address": "00:00:00:00:00:01", "Alias": "laptop", "Powered": not a.off,
                                         "Roles": dbus.Array(["central", "peripheral"], signature="s")},
                  "org.bluez.GattManager1": {}, "org.bluez.LEAdvertisingManager1": {"SupportedInstances": dbus.Byte(4), "ActiveInstances": dbus.Byte(0)}},
            DEV: {"org.bluez.Device1": {"Address": ADDR, "Alias": "Fake iPad", "Connected": False, "Adapter": dbus.ObjectPath(HCI)}},
        }


class Dev(dbus.service.Object):
    @dbus.service.method(PR, in_signature="ss", out_signature="v")
    def Get(self, iface, prop):
        return {"Address": ADDR, "Alias": "Fake iPad"}[prop]

    @dbus.service.signal(PR, signature="sa{sv}as")
    def PropertiesChanged(self, iface, changed, gone): pass


class Hci(dbus.service.Object):
    app = None; fds = {}; ids = {}; offers = 0

    def error(self, e): log("error", what=str(e))

    @dbus.service.method("org.bluez.GattManager1", in_signature="oa{sv}", async_callbacks=("ok", "bad"), sender_keyword="who")
    def RegisterApplication(self, path, opts, ok, bad, who=None):
        def got(objs):
            self.app = (who, objs); Hci.offers += 1
            log("offered", chars=sum("org.bluez.GattCharacteristic1" in o for o in objs.values()))
            ok()
            if a.pair and Hci.offers == 1:
                pass
            elif Hci.offers > 1 or not a.silent_first:
                GLib.timeout_add(200, self.connect)
            else:
                GLib.timeout_add(200, lambda: dev.PropertiesChanged("org.bluez.Device1", {"Connected": True}, []))
        bus.get_object(who, path, introspect=False).GetManagedObjects(dbus_interface=OM, reply_handler=got, error_handler=bad)

    @dbus.service.method("org.bluez.GattManager1", in_signature="o")
    def UnregisterApplication(self, path):
        log("withdrawn"); self.app = None

    @dbus.service.method("org.bluez.LEAdvertisingManager1", in_signature="o")
    def UnregisterAdvertisement(self, path): log("advert withdrawn")

    @dbus.service.method("org.bluez.LEAdvertisingManager1", in_signature="oa{sv}", async_callbacks=("ok", "bad"), sender_keyword="who")
    def RegisterAdvertisement(self, path, opts, ok, bad, who=None):
        def got(p):
            log("advert", props={k: str(v) for k, v in p.items()}); ok()
        bus.get_object(who, path, introspect=False).GetAll("org.bluez.LEAdvertisement1", dbus_interface=PR, reply_handler=got, error_handler=bad)

    def connect(self):
        if not self.app: return False
        dev.PropertiesChanged("org.bluez.Device1", {"Connected": True}, [])
        who, objs = self.app
        for path, ifs in objs.items():
            c = ifs.get("org.bluez.GattCharacteristic1")
            if not c or "NotifyAcquired" not in c: continue
            chrc = bus.get_object(who, path, introspect=False)

            def got(fd, mtu, path=path):
                n = fd.take(); rid = self.ids[path]
                self.fds[rid] = n, GLib.io_add_watch(n, GLib.IO_IN | GLib.IO_HUP, self.read, rid)
                log("subscribed", id=rid)

            def reference(v, chrc=chrc, path=path, got=got):
                # Never wait for the program here: it may be waiting for us, as with the real BlueZ.
                self.ids[path] = int(v[0])
                chrc.AcquireNotify(dbus.Dictionary({"device": dbus.ObjectPath(DEV), "mtu": dbus.UInt16(185)}, signature="sv"),
                                   dbus_interface="org.bluez.GattCharacteristic1", reply_handler=got, error_handler=self.error)
            bus.get_object(who, path + "/d", introspect=False).ReadValue(
                dbus.Dictionary({}, signature="sv"), dbus_interface="org.bluez.GattDescriptor1", reply_handler=reference, error_handler=self.error)
        return False

    def read(self, fd, cond, rid):
        data = os.read(fd, 512) if cond & GLib.IO_IN else b""
        if data:
            log("report", id=rid, hex=data.hex()); return True
        log("closed", id=rid); return False

    def drop(self):
        # The watch goes first: the number of a closed descriptor is soon used again.
        for fd, watch in self.fds.values(): GLib.source_remove(watch); os.close(fd)
        self.fds = {}
        dev.PropertiesChanged("org.bluez.Device1", {"Connected": False}, [])
        log("dropped"); return False


class Bluez(dbus.service.Object):
    @dbus.service.method("org.bluez.AgentManager1", in_signature="os", sender_keyword="who")
    def RegisterAgent(self, path, kind, who=None):
        log("agent", can=str(kind))
        self.agent = bus.get_object(who, path, introspect=False)
        GLib.timeout_add(2500, self.ask)

    def ask(self):
        def no(e): log("refused"); GLib.timeout_add(1500, self.ask)
        def yes(): log("confirmed"); hci.connect()
        self.agent.RequestConfirmation(dbus.ObjectPath(DEV), dbus.UInt32(482916), dbus_interface="org.bluez.Agent1", reply_handler=yes, error_handler=no, timeout=60)
        return False

    @dbus.service.method("org.bluez.AgentManager1", in_signature="o")
    def RequestDefaultAgent(self, path): pass

    @dbus.service.method("org.bluez.AgentManager1", in_signature="o")
    def UnregisterAgent(self, path): log("agent gone")

    @dbus.service.method("org.bluez.Adapter1", in_signature="o")
    def RemoveDevice(self, path): log("removed")


if a.pair: Bluez(bus, "/org/bluez")
Root(bus, "/"); hci = Hci(bus, HCI); dev = Dev(bus, DEV)
if a.drop_at: GLib.timeout_add(int(a.drop_at * 1000), hci.drop)
if a.back_at: GLib.timeout_add(int(a.back_at * 1000), hci.connect)
print("ready", flush=True)
GLib.MainLoop().run()
