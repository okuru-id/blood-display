"""Perkakas bersama untuk uji di simulator: perintah simctl, tangkapan layar, dan hasil periksa."""
import base64
import re
import struct
import subprocess
import sys
import zlib

UDID, APP = sys.argv[1], sys.argv[2]
BUNDLE = "com.kurob.blooddisplay"
RED, GREEN, BLUE, WHITE = (224, 32, 32), (32, 192, 32), (32, 64, 224), (240, 240, 240)
MAGENTA = (255, 0, 255)
failures = []


def simctl(*a, **k):
    return subprocess.run(["xcrun", "simctl", *a], check=True, capture_output=True, **k)


def check(what, ok, detail=""):
    print(f"{'LULUS' if ok else 'GAGAL'}  {what}{'  ' + str(detail) if detail != '' else ''}", flush=True)
    if not ok:
        failures.append(what)


def png(w, h, rgb):
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    rows = (b"\0" + bytes((*rgb, 255)) * w) * h
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")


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


def finish():
    print(f"\n{len(failures)} gagal" + "".join(f"\n  {f}" for f in failures))
    sys.exit(bool(failures))
