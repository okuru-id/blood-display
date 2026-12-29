"""Sisi laptop dari sambungan, untuk uji app iPad di simulator.

Simulator memakai jaringan komputernya, jadi 127.0.0.1:9000 di sini sama dengan ujung kabel USB
di iPad sungguhan.
"""
import json
import os
import re
import socket
import struct
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))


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


class Laptop:
    def __init__(self, wait=30, line=None):
        self.s = line
        end = time.time() + wait
        while self.s is None:
            try:
                self.s = socket.create_connection(("127.0.0.1", 9000), 2)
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

    def config(self, w, h, features=()):
        self.send({"type": "welcome", "pv": 3, "min": 1, **({"features": list(features)} if features else {})})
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
