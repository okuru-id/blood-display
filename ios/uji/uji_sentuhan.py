#!/usr/bin/env python3
"""Menyentuh app di simulator lewat UjiSentuhan, dan memeriksa pesan yang sampai ke laptop.

Pakai: uji_sentuhan.py UDID PERINTAH_UJI...
"""
import subprocess
import sys
import threading
import time

from laptop_tiruan import Laptop, pictures

failures = []


def check(what, ok, detail=""):
    print(f"{'LULUS' if ok else 'GAGAL'}  {what}{'  ' + str(detail) if detail != '' else ''}", flush=True)
    if not ok:
        failures.append(what)


def close(m, x, y):
    return m is not None and abs(m["x"] - x) < 0.02 and abs(m["y"] - y) < 0.02


subprocess.run(["xcrun", "simctl", "terminate", sys.argv[1], "com.kurob.ipaddisplay"], capture_output=True)
time.sleep(1)
test = subprocess.Popen(sys.argv[2:], stdout=open("/tmp/ujisentuhan.log", "w"), stderr=subprocess.STDOUT)
laptop = Laptop(180)
assert laptop.wait("hello", 20)
# UjiSentuhan lebih dulu melihat halaman utama dan memeriksa halaman pemasangan.
time.sleep(25)
frames, playing = pictures("tegak"), True


def play(laptop):
    while playing and laptop.closed is None:
        try:
            laptop.play(frames, 0.75)
        except OSError:
            return


def fingers(messages):
    """Memainkan ulang `touches`. Hasilnya kesalahan yang di laptop bisa menghentikan GNOME Shell."""
    down, wrong = set(), []
    for m in messages:
        if m.get("cancel"):
            down.clear()
        for p in m.get("points", []):
            if (p["phase"] == "down") == (p["id"] in down):
                wrong.append(p)
            (down.discard if p["phase"] == "up" else down.add)(p["id"])
    return wrong, down


def downs(got):
    return sum(p["phase"] == "down" for m in got for p in m.get("points", []))


def take(kinds, last, seconds=60):
    """Pesan masukan sampai `last` benar, dan sedikit sesudahnya."""
    end = time.time() + seconds
    while time.time() < end:
        got = [m for m in list(laptop.got) if m["type"] in kinds]
        if got and last(got):
            time.sleep(0.4)
            got = [m for m in list(laptop.got) if m["type"] in kinds]
            laptop.got.clear()
            return got
        time.sleep(0.02)
    print("tidak lengkap:", [m for m in laptop.got if m["type"] in kinds][-20:], flush=True)
    laptop.got.clear()
    return []


laptop.config(1640, 2360)
threading.Thread(target=play, args=(laptop,), daemon=True).start()
laptop.got.clear()
ANY = ("touch", "scroll", "click", "touches", "key")
up = lambda got: got[-1].get("phase") == "ended"

tap = take(ANY, up)
check("ketuk sampai sebagai klik", [m["phase"] for m in tap] == ["began", "ended"], tap)
check("di titik yang diketuk", len(tap) > 0 and close(tap[0], 0.25, 0.25))

drag = take(ANY, up)
phases = [m["phase"] for m in drag]
check("seret sampai utuh", len(drag) > 5 and phases[0] == "began" and phases[-1] == "ended" and set(phases[1:-1]) == {"moved"}, len(drag))
check("dari dan ke titik yang benar", len(drag) > 1 and close(drag[0], 0.3, 0.3) and close(drag[-1], 0.7, 0.6), drag[:1] + drag[-1:])

laptop.config(1640, 2360, ["rightClick", "keys"])
two = take(ANY, lambda got: got[-1]["type"] == "click")
check("dua jari mengetuk jadi klik kanan, tanpa klik kiri", [m["type"] for m in two] == ["touch", "click"] and two[0]["phase"] == "moved", two)

keys = take(ANY, lambda got: any(m.get("usage") == 4 and not m["down"] for m in got))
print("tombol:", keys, flush=True)
check("tombol keyboard sampai", [m["down"] for m in keys if m.get("usage") == 4] == [True, False])
check("Shift ikut dan dilepas", [m["down"] for m in keys if m.get("usage") in (225, 229)] == [True, False])

laptop.config(1640, 2360, ["multitouch"])
raw = take(ANY, lambda got: sum(p["phase"] == "up" for m in got for p in m.get("points", [])) >= 2)
points = [p for m in raw for p in m.get("points", [])]
check("multitouch: dua jari sampai apa adanya", {m["type"] for m in raw} == {"touches"} and sorted(p["id"] for p in points if p["phase"] == "down") == [0, 1], raw)

everything = list(raw)
held = take(ANY, lambda got: downs(got) == 1)
laptop.config(1640, 2360, ["multitouch"])
freed = take(ANY, lambda got: got[-1].get("cancel"), 5)
check("gambar dimulai ulang saat jari menempel: jarinya dilepas", bool(freed), freed)
again = take(ANY, lambda got: downs(got) and got[-1]["points"][-1]["phase"] == "up")
check("ketukan berikutnya utuh", downs(again) == 1, again)
everything += held + freed + again
check("tidak ada jari yang turun dua kali", fingers(everything) == ([], set()), fingers(everything))

take(ANY, lambda got: downs(got) == 1)
second = Laptop()
second.wait("hello")
second.config(1640, 2360, ["multitouch"])
threading.Thread(target=play, args=(second,), daemon=True).start()
laptop = second
again = take(ANY, lambda got: downs(got) and got[-1].get("points", [{}])[-1].get("phase") == "up")
check("menyambung ulang saat jari menempel: laptop baru hanya melihat ketukan utuh", downs(again) == 1 and fingers(again) == ([], set()), again)

held = take(ANY, lambda got: downs(got) == 1)
subprocess.run(["xcrun", "simctl", "launch", sys.argv[1], "com.apple.Preferences"], check=True, capture_output=True)
end = time.time() + 10
while time.time() < end and laptop.closed is None:
    time.sleep(0.05)
last = [m for m in laptop.got if m["type"] in (*ANY, "sleeping")]
check("app ke belakang layar saat jari menempel: dilepas, lalu pamit",
      last[-1:] == [{"type": "sleeping"}] and fingers(held + last) == ([], set()), last)

code = test.wait(120)
playing = False
check("isyarat di simulator berjalan", code == 0, code)
if failures:
    print(open("/tmp/ujisentuhan.log").read()[-6000:])
print(f"\n{len(failures)} gagal" + "".join(f"\n  {f}" for f in failures))
sys.exit(bool(failures))
