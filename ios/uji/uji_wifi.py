#!/usr/bin/env python3
"""Menguji jalan Wi-Fi app di simulator: siapa yang dilayani, pemasangan, kursor UDP, dan pindah jalan.

Pakai: uji_wifi.py UDID APP
"""
import base64
import os
import socket
import ssl
import tempfile
import time

from laptop_tiruan import Laptop, pictures
from simulator import *
from wifi_tiruan import PORT, Certificate, CursorPath, Line, pair, wifi_laptop

CODE = 123456
W, H = 1640, 2360
tall = pictures("tegak")
folder = tempfile.mkdtemp()
known, stranger = Certificate(folder, "dikenal"), Certificate(folder, "asing")


def relaunch(*arguments, **env):
    subprocess.run(["xcrun", "simctl", "terminate", UDID, BUNDLE], capture_output=True)
    time.sleep(0.5)
    simctl("launch", UDID, BUNDLE, *arguments, env={**os.environ, **{f"SIMCTL_CHILD_{k}": v for k, v in env.items()}})
    Laptop(30).s.close()


def showing_home(pixel):
    return all(min(pixel(x, 0.97)) > 225 for x in (0.1, 0.9))


def refused(what, **options):
    """Jabat tangan yang tidak lengkap. TLS 1.3 baru melaporkannya saat membaca."""
    try:
        line = Line(options.pop("certificate", None), **options)
        end = time.time() + 5
        data = line.recv(100) if time.time() < end else b"?"
        check(what, data == b"", data)
    except (OSError, ssl.SSLError) as e:
        check(what, True, type(e).__name__)


# Kelompok kunci yang ditawarkan program Linux. OpenSSL membacanya dari sini saat konteksnya dibuat.
print("OpenSSL:", ssl.OPENSSL_VERSION, os.environ.get("OPENSSL_CONF"), flush=True)
relaunch()
time.sleep(1)
try:
    socket.create_connection(("127.0.0.1", PORT), 2).close()
    check("Wi-Fi mati: tidak ada pintu di jaringan", False)
except OSError:
    check("Wi-Fi mati: tidak ada pintu di jaringan", True)

# Halaman pemasangan tertutup.
relaunch(UJI_KODE=str(CODE))
x = wifi_laptop(stranger)
m = x.wait("pairingNeeded")
check("sambungannya TLS 1.3", x.s.version == "TLSv1.3", x.s.version)
pad_print = x.s.print
check("laptop asing diminta memasangkan dulu", m is not None and m["open"] is False, m)
time.sleep(0.5)
check("lalu diputus, tanpa salam atau ping", x.closed is not None and not x.all("hello") and not x.all("ping"), x.got)
y = wifi_laptop(stranger)
check("memasangkan saat halamannya tertutup ditolak", isinstance(pair(y, CODE, stranger.print), str))
for _ in range(4):
    wifi_laptop(stranger).wait("pairingNeeded")
refused("tanpa sertifikat ditolak")
refused("TLS 1.2 ditolak", certificate=stranger, newest=ssl.TLSVersion.TLSv1_2)
raw = socket.create_connection(("127.0.0.1", PORT), 2)
raw.sendall(b"\0\0\0\2{}")
raw.settimeout(12)
try:
    data = raw.recv(1000)
except OSError as e:
    data = type(e).__name__.encode()
check("tanpa sandi tidak dilayani", b"hello" not in data and b"pairing" not in data, data)
found = subprocess.run(["dns-sd", "-t", "4", "-Z", "_ipaddisplay._tcp"], capture_output=True, text=True, timeout=20).stdout
check("diumumkan lewat Bonjour, dengan port dan nomornya", str(PORT) in found and "id=" in found and "v=1" in found, found[-400:])

# Halaman pemasangan terbuka.
relaunch(UJI_KODE=str(CODE), UJI_PASANGKAN="1")
time.sleep(4)
x = wifi_laptop(stranger)
m = x.wait("pairingNeeded")
check("halamannya terbuka", m is not None and m["open"] is True, m)
time.sleep(1)
screenshot("kode")
check("dan tetap terbuka", wifi_laptop(stranger).wait("pairingNeeded") == {"type": "pairingNeeded", "open": True})
x.config(W, H)
time.sleep(0.7)
check("layar dari laptop asing tidak diterima", x.closed is not None and not x.all("hello"), x.got)
x = wifi_laptop(stranger)
try:
    x.s.sendall(struct.pack(">I", 100000) + b"\0" * 100000)
except OSError:
    pass  # sudah diputus sebelum semuanya terkirim
time.sleep(0.7)
check("pesan besar dari laptop asing diputus", x.closed is not None)
x = wifi_laptop(stranger)
check("kode salah ditolak", pair(x, CODE ^ 1, stranger.print) == "code")
x = wifi_laptop(stranger)
check("kode yang salah di bit terakhir ditolak", pair(x, CODE ^ 1 << 19, stranger.print) == "code")
x = wifi_laptop(stranger)
check("sidik laptop yang lain ditolak (orang di tengah)", pair(x, CODE, known.print) == "code")
x = wifi_laptop(stranger)
x.wait("pairingNeeded")
x.send({"type": "pairStart", "v": 1, "name": "curang"})
x.wait("pairReady")
x.send({"type": "pairDone"})
failed = x.wait("pairFailed")
check("langsung mengaku selesai ditolak", failed is not None and failed["why"] == "order" and not x.all("hello"), failed)
time.sleep(0.5)
x = wifi_laptop(known)
hello = pair(x, CODE, known.print)
check("kode benar: terpasang dan disambut", isinstance(hello, dict) and hello["type"] == "hello", hello)
check("membawa nomor iPad dan kunci kursor", isinstance(hello, dict) and len(hello.get("id", "")) == 32 and len(base64.b64decode(hello.get("cursorKey", ""))) == 32)
time.sleep(1)
check("halaman utama sesudah terpasang", showing_home(screenshot("terpasang")))
check("sekali terpasang, halamannya tutup", wifi_laptop(stranger).wait("pairingNeeded") == {"type": "pairingNeeded", "open": False})

# Bahasa lain: pasangannya tetap, dan yang dikirim ke laptop tidak ikut berubah bahasa.
relaunch("-AppleLanguages", "(id)", UJI_KODE=str(CODE))
z = wifi_laptop(known)
before, hello = hello, z.wait("hello")
check("app berganti bahasa: laptop tetap dikenal", hello is not None, z.got[:2])
check("salamnya sama dalam bahasa lain", hello is not None and {**hello, "cursorKey": 0, "cursorPort": 0} == {**before, "cursorKey": 0, "cursorPort": 0}, hello)

# Sesudah app dibuka ulang, pasangannya masih dikenal.
relaunch(UJI_KODE=str(CODE))
z = wifi_laptop(known)
hello = z.wait("hello")
check("dikenal lagi sesudah app dibuka ulang", hello is not None, z.got[:2])
check("sidik iPad tetap sama", z.s.print == pad_print)
z.config(W, H)
z.play(tall, 5)
stats = z.all("stats")[-1]
print("angka:", stats, flush=True)
check("gambar lancar lewat Wi-Fi", stats["fps"] >= 40 and stats["transport"] == "wifi", stats["fps"])
corners(screenshot("wifi"), "gambar lewat Wi-Fi benar")

sprite = png(40, 40, MAGENTA)
z.send({"type": "cursorImg", "nw": 40 / W, "nh": 40 / H, "ax": 0, "ay": 0, "png": base64.b64encode(sprite).decode()})
time.sleep(0.3)
path = CursorPath(hello)
path.send(0.1, 0.4, count=5, key=b"k" * 32)
time.sleep(0.3)
check("kursor dengan kunci salah tidak diakui", not z.all("cursorAck"))
for i in range(1, 61):
    path.send(0.25 + 0.5 * i / 60, 0.25)
    time.sleep(1 / 120)
check("kursor UDP diakui", z.wait("cursorAck") is not None and len(z.all("cursorAck")) == 1)
path.send(0.25, 0.75, count=30)
time.sleep(0.5)
pixel = screenshot("kursor-udp")
check("penunjuk di letak terakhir, yang diputar ulang diabaikan",
      near(pixel(0.75 + 20 / W, 0.25 + 20 / H), MAGENTA) and near(pixel(0.25 + 20 / W, 0.75 + 20 / H), BLUE))

# Kabel dicolok, lalu dicabut di tengah pemakaian.
cable = Laptop()
hello = cable.wait("hello")
check("lewat kabel laptop tahu nomor iPad-nya", hello is not None and len(hello.get("id", "")) == 32 and "cursorKey" not in hello)
cable.config(W, H)
cable.play(tall, 1)
check("kabel mengambil alih, dan Wi-Fi diberi tahu", z.closed is not None and z.all("replaced") != [])
spare = wifi_laptop(known)
spare.wait("hello")
spare.send({"type": "welcome", "pv": 3, "min": 1})
cable.play(tall, 10)
check("cadangan Wi-Fi bertahan tanpa mengganggu", spare.closed is None and cable.closed is None)
cable.s.shutdown(socket.SHUT_RDWR)
time.sleep(1)
corners(screenshot("dicabut"), "kabel dicabut: gambar terakhir masih tampil")
spare.config(W, H)
spare.play(tall, 5)
corners(screenshot("pindah"), "lanjut lewat Wi-Fi")
check("tanpa sambungan baru", spare.closed is None)

# Melupakan pasangan.
spare.send({"type": "unpair"})
time.sleep(1)
check("laptop yang minta dilupakan diputus", spare.closed is not None)
check("dan harus dipasangkan lagi", wifi_laptop(known).wait("pairingNeeded") is not None)
finish()
