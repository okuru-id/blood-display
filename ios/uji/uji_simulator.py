#!/usr/bin/env python3
"""Menjalankan app di simulator iPad dan berperan sebagai laptop.

Simulator memakai jaringan komputernya, jadi 127.0.0.1:9000 di sini sama dengan ujung kabel USB
di iPad sungguhan. Pakai: uji_simulator.py UDID APP
"""
import base64
import json
import os
import re
import socket
import struct
import subprocess
import sys
import threading
import time
import zlib

UDID, APP = sys.argv[1], sys.argv[2]
BUNDLE = "com.kurob.ipaddisplay"
HERE = os.path.dirname(os.path.abspath(__file__))
RED, GREEN, BLUE, WHITE = (224, 32, 32), (32, 192, 32), (32, 64, 224), (240, 240, 240)
MAGENTA = (255, 0, 255)
failures = []


def simctl(*a, **k):
    return subprocess.run(["xcrun", "simctl", *a], check=True, capture_output=True, **k)


def check(what, ok, detail=""):
    print(f"{'LULUS' if ok else 'GAGAL'}  {what}{'  ' + str(detail) if detail != '' else ''}", flush=True)
    if not ok:
        failures.append(what)


def pictures(name):
    """Berkas H.264 dipotong menjadi satu gambar per potongan."""
    data = open(f"{HERE}/{name}.h264", "rb").read()
    starts = [m.start() - (data[m.start() - 1] == 0 if m.start() else 0) for m in re.finditer(b"\0\0\1", data)]
    units = [data[a:b] for a, b in zip(starts, starts[1:] + [len(data)])]
    out, current = [], b""
    for u in units:
        body = u.split(b"\0\0\1", 1)[1]
        kind = body[0] & 31
        # Bit pertama sesudah kepala irisan bernilai 1 kalau irisannya mulai dari blok pertama.
        first = kind in (1, 5) and body[1] & 0x80
        if (kind in (7, 9) or first) and any(k in (1, 5) for k in kinds(current)):
            out.append(current)
            current = b""
        current += u
    return out + [current]


def kinds(data):
    return [data[m.end()] & 31 for m in re.finditer(b"\0\0\1", data)]


def png(w, h, rgb):
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    rows = (b"\0" + bytes((*rgb, 255)) * w) * h
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")


class Laptop:
    def __init__(self, wait=30):
        end = time.time() + wait
        while True:
            try:
                self.s = socket.create_connection(("127.0.0.1", 9000), 2)
                break
            except OSError:
                if time.time() > end:
                    raise
                time.sleep(0.3)
        self.s.settimeout(None)
        self.s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.got, self.closed, self.lock = [], None, threading.Lock()
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        buf = b""
        while True:
            try:
                d = self.s.recv(65536)
            except OSError:
                d = b""
            if not d:
                self.closed = time.time()
                return
            buf += d
            while len(buf) >= 4 and len(buf) >= 4 + (n := struct.unpack(">I", buf[:4])[0]):
                m = json.loads(buf[4:4 + n])
                buf = buf[4 + n:]
                self.got.append(m)
                if m["type"] == "ping":
                    self.send({"type": "pong", "t": m["t"], "mt": time.time() * 1000})

    def raw(self, payload):
        with self.lock:
            self.s.sendall(struct.pack(">I", len(payload)) + payload)

    def send(self, m):
        try:
            self.raw(json.dumps(m).encode())
        except OSError:
            pass

    def all(self, kind):
        return [m for m in list(self.got) if m["type"] == kind]

    def wait(self, kind, seconds=5, count=1):
        end = time.time() + seconds
        while time.time() < end:
            if len(self.all(kind)) >= count:
                return self.all(kind)[-1]
            time.sleep(0.02)
        return None

    def config(self, w, h):
        self.send({"type": "welcome", "pv": 3, "min": 1})
        self.send({"type": "streamConfig", "codec": "h264", "width": w, "height": h, "framesPerSecond": 60})

    def picture(self, data, stamped=True):
        now = time.time() * 1000
        self.raw((json.dumps({"cap": round(now, 1), "snd": round(now, 1)}).encode() if stamped else b"") + data)

    def play(self, frames, seconds):
        """Mengirim 60 gambar per detik, dengan kursor yang ikut bergerak."""
        start, i = time.time(), 0
        while time.time() - start < seconds:
            self.picture(frames[i % len(frames)])
            i += 1
            time.sleep(max(0, start + i / 60 - time.time()))


def screenshot(name):
    simctl("io", UDID, "screenshot", f"/tmp/{name}.png")
    subprocess.run(["sips", "-s", "format", "bmp", f"/tmp/{name}.png", "--out", f"/tmp/{name}.bmp"], check=True, capture_output=True)
    subprocess.run(["sips", "-Z", "420", "-s", "format", "jpeg", "-s", "formatOptions", "60", f"/tmp/{name}.png", "--out", f"/tmp/{name}.jpg"], check=True, capture_output=True)
    print(f"GAMBAR {name} {base64.b64encode(open(f'/tmp/{name}.jpg', 'rb').read()).decode()}", flush=True)
    d = open(f"/tmp/{name}.bmp", "rb").read()
    at, w, h, bits = struct.unpack("<I", d[10:14])[0], *struct.unpack("<ii", d[18:26]), struct.unpack("<H", d[28:30])[0]
    step, row = bits // 8, (w * bits + 31) // 32 * 4

    def pixel(x, y):
        px, py = int(x * w), int(y * abs(h))
        o = at + (abs(h) - 1 - py if h > 0 else py) * row + px * step
        return d[o + 2], d[o + 1], d[o]

    return pixel


def near(a, b):
    return all(abs(x - y) <= 45 for x, y in zip(a, b))


def corners(pixel, what, top=0.0, bottom=1.0):
    y = lambda v: top + v * (bottom - top)
    seen = [pixel(0.1, y(0.1)), pixel(0.9, y(0.1)), pixel(0.1, y(0.9)), pixel(0.9, y(0.9))]
    check(what, all(near(a, b) for a, b in zip(seen, (RED, GREEN, BLUE, WHITE))), seen)


def pid():
    out = simctl("spawn", UDID, "launchctl", "list", text=True).stdout
    m = re.search(rf"^(\d+)\s.*{re.escape(BUNDLE)}", out, re.M)
    return m and m.group(1)


tall, wide = pictures("tegak"), pictures("mendatar")
print(f"{len(tall)} dan {len(wide)} gambar", flush=True)
simctl("install", UDID, APP)
simctl("launch", UDID, BUNDLE)

a = Laptop(60)
hello = a.wait("hello")
first_pid = pid()
check("app menjawab dan memperkenalkan diri", hello is not None and hello["pv"] == 3, hello)
check("ukuran panel iPad", sorted((hello["pixelsWide"], hello["pixelsHigh"])) == [1640, 2360])
check("app mengirim ping", a.wait("ping") is not None)
time.sleep(2)
screenshot("menunggu")

W, H = 1640, 2360
a.config(W, H)
a.picture(tall[1])
check("minta gambar kunci kalau yang pertama gambar biasa", a.wait("kf", 3) is not None)

sprite = png(40, 40, MAGENTA)
a.send({"type": "cursorImg", "nw": 40 / W, "nh": 40 / H, "ax": 0, "ay": 0, "png": base64.b64encode(sprite).decode()})
a.send({"type": "cursor", "x": 0.25, "y": 0.25, "v": 1})
a.play(tall, 6)
stats = a.all("stats")[-1]
print("angka:", stats, flush=True)
check("gambar diputar lancar", stats["fps"] >= 40, stats["fps"])
check("jeda dilaporkan dan masuk akal", 0 < stats.get("e2e50", -1) < 200, stats.get("e2e50"))
pixel = screenshot("tegak")
corners(pixel, "warna dan letak gambar benar")
check("penunjuk mouse di tempatnya", near(pixel(0.25 + 20 / W, 0.25 + 20 / H), MAGENTA), pixel(0.25 + 20 / W, 0.25 + 20 / H))
check("di samping penunjuk tetap gambar", near(pixel(0.25 - 10 / W, 0.25 + 20 / H), RED))

for i in range(1, 121):
    a.send({"type": "cursor", "x": 0.25 + 0.5 * i / 120, "y": 0.25, "v": 1})
    time.sleep(1 / 120)
time.sleep(0.5)
pixel = screenshot("kursor")
check("penunjuk mouse berpindah tanpa gambar baru", near(pixel(0.75 + 20 / W, 0.25 + 20 / H), MAGENTA) and near(pixel(0.25 + 20 / W, 0.25 + 20 / H), RED))
a.send({"type": "cursor", "v": 0})
time.sleep(0.3)
pixel = screenshot("kursor-hilang")
check("penunjuk mouse bisa disembunyikan", near(pixel(0.75 + 20 / W, 0.25 + 20 / H), GREEN))

b = Laptop()
check("sambungan yang hanya bertanya dijawab", b.wait("hello") is not None)
before = len(a.all("ping"))
b.s.close()
time.sleep(2)
check("dan tidak memutus yang sedang berjalan", a.closed is None and len(a.all("ping")) > before)

asked = len(a.all("kf"))
broken = bytearray(tall[0])
cut = [m.end() for m in re.finditer(b"\0\0\1", tall[0]) if tall[0][m.end()] & 31 == 5][0]
broken[cut + 1:cut + 60] = b"\xff" * 59
a.picture(bytes(broken))
for f in tall[1:4]:
    a.picture(f)
time.sleep(1)
print("permintaan gambar kunci sesudah gambar rusak:", len(a.all("kf")) - asked, flush=True)
a.play(tall, 1)
corners(screenshot("pulih"), "pulih sesudah gambar rusak")

a.config(2360, 1640)
a.play(wide, 2)
band = (1640 / 2360) ** 2 / 2
corners(screenshot("mendatar"), "gambar berganti ukuran", 0.5 - band, 0.5 + band)

c = Laptop()
c.wait("hello")
c.config(W, H)
c.play(tall, 1)
check("laptop yang menyambung ulang mengambil alih", a.closed is not None and c.closed is None)
corners(screenshot("ambil-alih"), "gambar sambungan baru tampil")

c.s.sendall(b"\xff\xff\xff\xff" + b"x" * 100)
time.sleep(1)
check("data kacau memutus sambungan", c.closed is not None)
d = Laptop()
check("sesudah itu app masih menjawab", d.wait("hello") is not None)
time.sleep(1)
screenshot("putus")

d.config(W, H)
d.play(tall, 1)
simctl("launch", UDID, "com.apple.Preferences")
gone = d.wait("sleeping", 8)
check("pamit saat app ke belakang layar", gone is not None)
time.sleep(1)
check("dan menutup sambungannya", d.closed is not None)
simctl("launch", UDID, BUNDLE)
e = Laptop()
check("menjawab lagi saat app dibuka", e.wait("hello") is not None)
e.config(W, H)
e.play(tall, 2)
corners(screenshot("kembali"), "gambar tampil lagi")
check("app tidak pernah crash", first_pid is not None and pid() == first_pid, f"{first_pid} {pid()}")

print(f"\n{len(failures)} gagal" + "".join(f"\n  {f}" for f in failures))
sys.exit(bool(failures))
