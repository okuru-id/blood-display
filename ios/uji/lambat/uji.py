#!/usr/bin/env python3
"""Percobaan: apakah app menerima gambar besar dengan lancar lewat jaringan yang mirip Wi-Fi.

Pakai: uji.py UDID APP
Pengirimnya menahan gambar baru selama terlalu banyak data yang belum diakui, seperti program Linux.
"""
import os
import socket
import statistics
import sys
import tempfile
import threading
import time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from laptop_tiruan import Laptop, pictures
from simulator import *
from wifi_tiruan import Certificate, pair, wifi_laptop

CODE = 123456
SO_NWRITE = 0x1024
folder = tempfile.mkdtemp()
known = Certificate(folder, "dikenal")
frames = pictures("lambat/besar")
print(len(frames), "gambar; terbesar", max(map(len, frames)) // 1024, "KB; biasa", statistics.median(map(len, frames)) // 1024, "KB", flush=True)


def shell(*a):
    subprocess.run(["sudo", *a], check=True, capture_output=True)


def road(mtu, delay, rate):
    shell("ifconfig", "lo0", "mtu", str(mtu))
    subprocess.run(["sudo", "pfctl", "-d"], capture_output=True)
    if delay is None:
        return
    for pipe in ("1", "2"):
        shell("dnctl", "pipe", pipe, "config", "delay", f"{delay}ms", "bw", f"{rate}Mbit/s", "queue", "100")
    rules = "dummynet in quick on lo0 proto tcp from any to any port 9001 pipe 1\ndummynet in quick on lo0 proto tcp from any port 9001 to any pipe 2\n"
    r = subprocess.run(["sudo", "pfctl", "-e", "-f", "-"], input=rules, text=True, capture_output=True)
    print("pf:", r.returncode, r.stderr.strip().replace("\n", " | ")[-200:], flush=True)


def play(z, name, seconds=8, bps=20e6):
    seen = len(z.all("stats"))
    asked = len(z.all("kf"))
    raw = z.s.s
    line_up = max(bps / 8 * (1 / 60 + 0.01), 24576)
    start, i, slot, held, untaken = time.time(), 0, 0, 0, []
    while time.time() - start < seconds and z.closed is None:
        waiting = raw.getsockopt(socket.SOL_SOCKET, SO_NWRITE)
        untaken.append(waiting)
        if waiting < line_up:
            z.picture(frames[i % len(frames)])
            i += 1
        else:
            held += 1
        slot += 1
        time.sleep(max(0, start + slot / 60 - time.time()))
    took = time.time() - start
    stats = z.all("stats")[seen:]
    print(f"HASIL {name}: dikirim {i / took:.0f}/dtk, ditahan {held}, app {[s['fps'] for s in stats]} fps, "
          f"e2e50 {[s.get('e2e50') for s in stats]}, rtt {stats and stats[-1].get('rtt')}, "
          f"kf {len(z.all('kf')) - asked}, belum diakui p50/maks {statistics.median(untaken) / 1024:.0f}/{max(untaken) / 1024:.0f} KB, tutup {z.closed is not None}", flush=True)


def launch(**env):
    subprocess.run(["xcrun", "simctl", "terminate", UDID, BUNDLE], capture_output=True)
    time.sleep(0.5)
    simctl("launch", UDID, BUNDLE, env={**os.environ, **{f"SIMCTL_CHILD_{k}": v for k, v in env.items()}})
    Laptop(30).s.close()


simctl("install", UDID, APP)
road(16384, None, 0)
launch(UJI_KODE=str(CODE), UJI_PASANGKAN="1")
time.sleep(4)
x = wifi_laptop(known)
print("pasang:", isinstance(pair(x, CODE, known.print), dict), flush=True)
x.s.close()
for name, mtu, delay, rate in (("langsung", 16384, None, 0), ("mtu 1500", 1500, None, 0), ("2 ms 200 Mbps", 1500, 2, 200),
                               ("5 ms 80 Mbps", 1500, 5, 80), ("15 ms 60 Mbps", 1500, 15, 60)):
    road(mtu, delay, rate)
    try:
        z = wifi_laptop(known)
        z.wait("hello")
        z.config(2360, 1640)
        play(z, name)
        z.s.close()
    except Exception as e:
        print("HASIL", name, "gagal:", repr(e), flush=True)
    time.sleep(1)
# Kabel, sebagai pembanding: jalan yang sama tanpa TLS dan tanpa Network.framework.
road(16384, None, 0)
c = Laptop()
c.wait("hello")
c.config(2360, 1640)
c.play(frames, 6)
print("HASIL kabel:", [(s["fps"], s.get("e2e50"), s.get("dec50")) for s in c.all("stats")], flush=True)
