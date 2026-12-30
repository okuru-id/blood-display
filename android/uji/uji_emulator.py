#!/usr/bin/env python3
"""Berperan sebagai laptop terhadap app Android sungguhan di emulator, lewat kabel (adb) dan Wi-Fi.

    uji_emulator.py APK FOLDER        FOLDER berisi Tamu.dex, dan menerima tangkapan layar

Butuh satu emulator yang sudah menyala dengan image tanpa Google Play (`adb root` dipakai), ffmpeg, dan
python3-cryptography. Yang tidak bisa dibuktikan di sini: radio Wi-Fi, dan dekoder perangkat keras.
"""
import base64, collections, hashlib, json, math, os, re, socket, ssl, struct, subprocess, sys, threading, time, zlib

apk, folder = sys.argv[1], sys.argv[2]
APP = "com.kurob.blooddisplay"
CABLE = sys.argv[3] if len(sys.argv) > 3 else f"localabstract:{APP}"
LAMA = CABLE.startswith("tcp:")
bad = []


def adb(*words, check=True, text=True):
    r = subprocess.run(["adb", *words], capture_output=True, text=text, timeout=120)
    if check and r.returncode:
        raise SystemExit(f"adb {' '.join(words)}: {r.stderr or r.stdout}")
    return r.stdout


def cek(ok, what):
    print(("lulus  " if ok else "GAGAL  ") + what, flush=True)
    if not ok:
        bad.append(what)


def forward(to):
    return int(adb("forward", "tcp:0", to).strip())


class Laptop:
    """Satu sambungan ke app. Pesannya dicatat, dan ping dijawab, di utasnya sendiri."""

    def __init__(self, sock):
        self.sock, self.got, self.gone = sock, [], False
        self.lock = threading.Lock()
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        buf = b""
        try:
            while True:
                d = self.sock.recv(65536)
                if not d:
                    break
                buf += d
                while len(buf) >= 4 and len(buf) >= 4 + struct.unpack(">I", buf[:4])[0]:
                    n = struct.unpack(">I", buf[:4])[0]
                    m, buf = json.loads(buf[4:4 + n]), buf[4 + n:]
                    if m["type"] == "ping":
                        self.send(type="pong", t=m["t"], mt=time.time() * 1000)
                    self.got.append(m)
        except (OSError, ValueError):
            pass
        self.gone = True

    def raw(self, data):
        with self.lock:
            self.sock.sendall(struct.pack(">I", len(data)) + data)

    def send(self, **m):
        try:
            self.raw(json.dumps(m).encode())
        except OSError:
            self.gone = True

    def wait(self, kind, seconds=8, after=0):
        end = time.time() + seconds
        while time.time() < end:
            for m in self.got[after:]:
                if m["type"] == kind:
                    return m
            if self.gone and not any(m["type"] == kind for m in self.got[after:]):
                return None
            time.sleep(0.02)
        return None

    def close(self):
        try:
            self.sock.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        self.sock.close()

    def begin(self, w, h):
        self.send(type="welcome", pv=3, min=1, features=["multitouch", "rightClick", "keys"])
        self.send(type="streamConfig", codec="h264", width=w, height=h, framesPerSecond=60)


def pointer_at(box, x, y):
    return box is not None and all(abs(a - b) <= 4 for a, b in zip(box, (x, y, x + side, y + side)))


def cable():
    s = socket.create_connection(("127.0.0.1", forward(CABLE)), 5)
    s.settimeout(None)
    s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    return Laptop(s)


def video(w, h, source, frames, more=""):
    """Gambar-gambar H.264, masing-masing satu unit Annex B lengkap."""
    raw = subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", f"{source}={more}s={w}x{h}:r=60", "-frames:v", str(frames),
                          "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency", "-pix_fmt", "yuv420p", "-b:v", "8M",
                          "-g", "30", "-x264-params", "aud=1:slices=1", "-f", "h264", "-"], capture_output=True, check=True).stdout
    cuts = [m.start() for m in re.finditer(b"\0\0\0\1\x09", raw)] + [len(raw)]
    return [raw[a:b] for a, b in zip(cuts, cuts[1:])]


def show(link, frame):
    link.raw(json.dumps({"cap": round(time.time() * 1000, 1)}).encode() + frame)


def png(side, rgba):
    line = b"\0" + bytes(rgba) * side
    part = lambda k, d: struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", side, side, 8, 6, 0, 0, 0)) + part(b"IDAT", zlib.compress(line * side)) + part(b"IEND", b"")


def screenshot(name):
    data = adb("exec-out", "screencap", "-p", text=False)
    open(f"{folder}/{name}.png", "wb").write(data)
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", "-", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], input=data, capture_output=True, check=True).stdout
    w, h = struct.unpack(">II", data[16:24])
    return w, h, raw


def magenta(shot):
    """Kotak yang memuat semua titik magenta: kiri, atas, kanan, bawah."""
    w, h, raw = shot
    xs, ys = [], []
    for y in range(0, h, 2):
        row = raw[y * w * 3:(y + 1) * w * 3]
        for x in range(0, w, 2):
            r, g, b = row[3 * x:3 * x + 3]
            if r > 200 and g < 60 and b > 200:
                xs.append(x)
                ys.append(y)
    if not xs:
        dots = [tuple(raw[3 * (y * w + x):3 * (y * w + x) + 3]) for y in (h // 4, h // 2) for x in range(0, w, w // 8)]
        print("angka  tidak ada magenta; warna di seperempat dan tengah layar:", dots, flush=True)
    return (min(xs), min(ys), max(xs) + 1, max(ys) + 1) if xs else None


def circle(link, seconds, start):
    """Mouse yang berputar, 120 letak per detik. Mengembalikan nomor urut terakhir."""
    n, t0 = start, time.time()
    while time.time() - t0 < seconds:
        n += 1
        a = (time.time() - t0) * 3
        link.send(type="cursor", x=round(0.5 + 0.3 * math.cos(a), 5), y=round(0.5 + 0.3 * math.sin(a), 5), v=1, s=n)
        time.sleep(max(0, t0 + (n - start) / 120 - time.time()))
    return n


def main_thread_work(seconds, during):
    """Pekerjaan utas utama app selama `during` berjalan: jumlah gambar, lama tiap gambar, dan yang dikerjakannya."""
    trace = subprocess.Popen(["adb", "shell", "atrace", "-b", "16384", "-t", str(seconds), "-a", APP, "view", "gfx"], stdout=subprocess.PIPE, text=True)
    time.sleep(1.5)
    during()
    text = trace.communicate(timeout=90)[0]
    pid = adb("shell", "pidof", APP).strip()
    # "postAndWait" adalah menunggu GPU, yang di emulator ditiru prosesor: dihitung terpisah.
    stack, names, frames, waited = [], collections.Counter(), [], 0
    for m in re.finditer(rf"-{pid} .*? (\d+\.\d+): tracing_mark_write: ([BE])(?:\|{pid})?\|?(.*)", text):
        at, what, name = float(m[1]) * 1000, m[2], m[3].strip()
        if what == "B":
            stack.append((name, at))
            names[re.sub(r"[\d.]+", "N", name)] += 1
        elif stack:
            name, began = stack.pop()
            if name == "postAndWait":
                waited += at - began
            elif re.match(r"Choreographer#doFrame \d", name):
                frames.append(at - began - waited)
                waited = 0
    frames.sort()
    return {"gambar": len(frames), "ms utas utama (tengah)": round(frames[len(frames) // 2], 2) if frames else 0,
            "tata ulang": names["AndroidOwner:measureAndLayout"] + names["layout"]}


def prefs(name, body):
    path = f"/data/data/{APP}/shared_prefs"
    text = f"<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>{body}</map>"
    code = base64.b64encode(text.encode()).decode()
    adb("shell", f"run-as {APP} sh -c 'mkdir -p {path} && echo {code} | base64 -d > {path}/{name}.xml'")


def start_app():
    adb("shell", "am", "force-stop", APP)
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    time.sleep(3)


key = f"{folder}/laptop.pem"
subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256", "-nodes", "-days", "9000", "-subj", "/CN=Laptop",
                "-keyout", key, "-out", key + ".crt"], check=True, capture_output=True)
open(key, "a").write(open(key + ".crt").read())
print_of = hashlib.sha256(ssl.PEM_cert_to_DER_cert(open(key + ".crt").read())).hexdigest()

adb("install", "-r", "-g", apk)
adb("shell", "settings", "put", "global", "stay_on_while_plugged_in", "7")
adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
adb("shell", "wm", "dismiss-keyguard")
# Tanpa GPU, layar penuh sebuah tablet terlalu berat; dan pemberitahuan layar penuh menutupi serta meredupkan app.
adb("shell", "wm", "size", "1280x800")
adb("shell", "wm", "density", "160")
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
adb("shell", "pm", "clear", APP)
if not LAMA:
    # Seperti sesudah dipasangkan; pemasangannya sendiri diuji di PairingTest.
    prefs("paired", f'<string name="laptop-terpasang">{print_of} 1 Laptop Uji</string>')
    prefs("blood-display", '<boolean name="wifi" value="true" />')
start_app()

# Kabel, dengan adbd biasa (uid shell)
kabel = cable()
hello = kabel.wait("hello")
cek(hello is not None, "app menyapa laptop lewat kabel")
if not hello:
    print(adb("logcat", "-d", "-s", "BloodDisplay", "AndroidRuntime"))
    raise SystemExit(1)
W, H = hello["pixelsWide"] // 2 * 2, hello["pixelsHigh"] // 2 * 2
moving = video(W, H, "testsrc2", 90)
green = video(W, H, "color", 1, "c=0x00c000:")[0]
kabel.begin(W, H)
side = 60
kabel.send(type="cursorImg", png=base64.b64encode(png(side, (255, 0, 255, 255))).decode(), nw=side / W, nh=side / H, ax=0.0, ay=0.0)
for _ in range(4):
    show(kabel, green)
    time.sleep(0.1)
time.sleep(1.5)

# Mouse bergerak, gambar diam
last = 0


def turn():
    global last
    last = circle(kabel, 3, last)


work = main_thread_work(5, turn)
print("angka  selama mouse berputar 3 detik:", work, flush=True)
stats = [m for m in kabel.got if m["type"] == "stats" and m.get("cur", 0) > 50]
if stats:
    print("angka  penunjuk menurut app:", [(m["cur"], m.get("cur95")) for m in stats], flush=True)
if not LAMA:
    cek(work["gambar"] > 20, "penunjuk digambar terus selama mouse bergerak")
    cek(work["tata ulang"] <= 5, "menggerakkan penunjuk tidak menata ulang jendela")
    cek(bool(stats), "app menghitung letak penunjuk")
kabel.send(type="cursor", x=0.25, y=0.5, v=1, s=last + 1)
time.sleep(0.7)
shot = screenshot("penunjuk")
box = magenta(shot)
want = (shot[0] * 0.25, shot[1] * 0.5)
print("angka  penunjuk di", box, "seharusnya mulai", want, flush=True)
cek(pointer_at(box, *want), "penunjuk tampil di tempat dan ukuran yang benar")

# Gambar terakhir harus tampil walau tidak ada gambar sesudahnya
kabel.send(type="cursor", x=0.25, y=0.5, v=0, s=last + 2)
for f in moving:
    show(kabel, f)
    time.sleep(1 / 60)
show(kabel, green)
time.sleep(3)
w, h, raw = screenshot("terakhir")
at = (h // 2 * w + w // 2) * 3
print("angka  warna tengah layar:", tuple(raw[at:at + 3]), flush=True)
cek(raw[at] < 60 and raw[at + 1] > 130 and raw[at + 2] < 60, "gambar terakhir tampil tanpa menunggu gambar berikutnya")

if LAMA:
    raise SystemExit(1 if bad else 0)

# Yang bukan adbd
old = socket.create_connection(("127.0.0.1", forward("tcp:9000")), 5)
old.settimeout(3)
try:
    cek(old.recv(10) == b"", "port 9000 tidak melayani siapa pun")
except OSError:
    cek(True, "port 9000 tidak melayani siapa pun")

# Wi-Fi, disiapkan selama kabel dipakai
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
ctx.check_hostname, ctx.verify_mode = False, ssl.CERT_NONE
ctx.minimum_version = ssl.TLSVersion.TLSv1_3
ctx.load_cert_chain(key)
wifi = Laptop(ctx.wrap_socket(socket.create_connection(("127.0.0.1", forward("tcp:9001")), 5)))
wifi.sock.settimeout(None)
h2 = wifi.wait("hello")
cek(h2 is not None and h2.get("id") == hello.get("id") and "cursorKey" in h2, "app menyapa laptop yang sama lewat Wi-Fi")
wifi.send(type="welcome", pv=3, min=1, features=[])
locks = lambda: "blood-display:layar" in adb("shell", "dumpsys", "wifi")
time.sleep(1)
cek(not kabel.gone and not locks(), "Wi-Fi cadangan tidak mengganggu kabel, dan radio boleh tidur")

# Kabel dicabut: laptop melanjutkan di Wi-Fi
kabel.close()
wifi.send(type="streamConfig", codec="h264", width=W, height=H, framesPerSecond=60)
seen = len(wifi.got)
for f in moving:
    show(wifi, f)
    time.sleep(1 / 60)
time.sleep(1.5)
s = wifi.wait("stats", after=seen)
print("angka  sesudah kabel dicabut:", s, flush=True)
cek(s is not None and s["fps"] > 10 and s["transport"] == "wifi", "gambar pindah dari kabel ke Wi-Fi")
show(wifi, green)
cek(locks(), "radio ditahan bangun selama layar tampil lewat Wi-Fi")

# Mouse berputar, tetapi letaknya diantar bergerombol seperti oleh radio: ditahan 35 ms, lalu dilepas sekaligus.
wifi.send(type="cursorImg", png=base64.b64encode(png(side, (255, 0, 255, 255))).decode(), nw=side / W, nh=side / H, ax=0.0, ay=0.0)
seen, t0, held = len(wifi.got), time.time(), []
for i in range(120 * 5):
    now = time.time()
    a = (now - t0) * 3
    held.append(dict(type="cursor", x=round(0.5 + 0.3 * math.cos(a), 5), y=round(0.5 + 0.3 * math.sin(a), 5), v=1, s=last + 10 + i, t=round(now * 1000 % 1e9, 1)))
    if i % 40 not in (1, 2, 3, 4):
        for m in held:
            wifi.send(**m)
        held = []
    time.sleep(max(0, t0 + (i + 1) / 120 - time.time()))
wifi.send(type="cursor", x=0.25, y=0.5, v=1, s=last + 900, t=round(time.time() * 1000 % 1e9, 1))
time.sleep(2.2)
told = [{k: m.get(k) for k in ("cur", "cur95", "draw", "held", "miss")} for m in wifi.got[seen:] if m["type"] == "stats" and m.get("draw")]
print("angka  penunjuk yang diratakan:", told, flush=True)
cek(any(m["draw"] > 8 and 15 < m["held"] <= 50 for m in told), "letak yang bergerombol diputar ulang, ditahan secukupnya")
cek(pointer_at(magenta(screenshot("rata")), shot[0] * 0.25, shot[1] * 0.5), "penunjuk yang diratakan berhenti tepat di letak terakhir")

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
n = struct.pack(">Q", 1)
sealed = n + AESGCM(base64.b64decode(h2["cursorKey"])).encrypt(bytes(4) + n, json.dumps(dict(type="cursor", x=0.6, y=0.5, v=1, s=10 ** 6)).encode(), None)
adb("push", f"{folder}/Tamu.dex", "/data/local/tmp/Tamu.dex")
guest = "CLASSPATH=/data/local/tmp/Tamu.dex app_process / Tamu"
wifi.send(type="cursorImg", png=base64.b64encode(png(side, (255, 0, 255, 255))).decode(), nw=side / W, nh=side / H, ax=0.0, ay=0.0)
adb("shell", f"{guest} udp {h2['cursorPort']} {sealed.hex()}")
cek(wifi.wait("cursorAck", 5) is not None, "app membuka letak penunjuk dari UDP dan mengakuinya")
time.sleep(0.7)
box = magenta(screenshot("udp"))
cek(pointer_at(box, shot[0] * 0.6, shot[1] * 0.5), "letak dari UDP tampil di layar")

# Kabel dicolok lagi
kabel = cable()
cek(kabel.wait("hello") is not None, "app menyapa lagi lewat kabel")
kabel.begin(W, H)
show(kabel, moving[0])
cek(wifi.wait("replaced", 5) is not None, "Wi-Fi diberi tahu bahwa kabel menggantikannya")
time.sleep(1)
cek(not locks(), "radio dilepas lagi sesudah pindah ke kabel")
wifi.close()

# App ke belakang layar dan kembali: soket kabelnya harus bisa dibuka lagi
adb("shell", "input", "keyevent", "KEYCODE_HOME")
cek(kabel.wait("sleeping", 5) is not None, "laptop diberi tahu saat app ke belakang layar")
kabel.close()
adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
time.sleep(1.5)
kabel = cable()
cek(kabel.wait("hello") is not None, "app bisa disambungkan lagi sesudah kembali tampil")
kabel.close()

# App lain. SELinux dilonggarkan, supaya yang menolak benar-benar app-nya.
adb("root")
time.sleep(3)
adb("wait-for-device")
adb("shell", "setenforce", "0")
# /data/local/tmp hanya bisa dibuka oleh shell.
adb("shell", "cp /data/local/tmp/Tamu.dex /data/Tamu.dex && chmod 644 /data/Tamu.dex")
said = adb("shell", f"su 10999 sh -c 'CLASSPATH=/data/Tamu.dex app_process / Tamu abstrak {APP}'", check=False).strip()
print("angka ", said, flush=True)
cek("uid 10999 dapat -1" in said, "app lain ditolak di soket kabel")
kabel = cable()
cek(kabel.wait("hello") is not None, "adbd sebagai root tetap diterima")
kabel.close()
adb("shell", "setenforce", "1")

crash = adb("logcat", "-d", "-b", "crash")
own = f"Process: {APP}" in crash or f"Cmdline: {APP}" in crash
cek(not own, "app tidak crash")
if own:
    print(crash[-4000:])
print(f"{len(bad)} gagal" if bad else "semua lulus")
raise SystemExit(1 if bad else 0)
