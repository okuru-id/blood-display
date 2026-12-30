#!/usr/bin/env python3
"""Stand-in for the app Blood Display: Wi-Fi with pairing, and the cable beside it.

It is the iPad's app, with a pretended usbmuxd, or with --adb the Android's, with a pretended adb server.

Follows docs of the app's protocol closely and complains about everything the
laptop does against it. What it does when is a list of steps, one JSON object
a line on standard input or in --plan: {"at": 3, "do": "unplug"}.

  plug, unplug        the cable
  page, nopage        the pairing page with its code (printed as {"code": ...})
  wifi, nowifi        the network listener and its announcement
  drop                breaks every network connection without a word
  mute                the cable stays connected and says nothing any more
  other               another laptop takes the screen
  unpair              the iPad forgets the laptop
  rotate              turns the iPad
  touch               a finger goes down and stays
  circle              a pen hovers in circles for three seconds
  quit
"""
import argparse, base64, hashlib, hmac, json, math, os, plistlib, secrets, select, socket, ssl, struct, subprocess, sys, threading, time

from cryptography.hazmat.primitives.ciphers.aead import AESGCM, ChaCha20Poly1305

ap = argparse.ArgumentParser()
ap.add_argument("--out", required=True)
ap.add_argument("--socket", default="", help="Unix socket of the pretended usbmuxd")
ap.add_argument("--adb", default="", help="be an Android with this serial, behind an adb server on port 5037")
ap.add_argument("--stranger", default="", help="another device on the same cable server: SERIAL:ID")
ap.add_argument("--old-app", action="store_true", help="the Android's app does not listen where the laptop asks")
ap.add_argument("--plan", default="")
ap.add_argument("--laptop", required=True, help="the laptop's key file: Python can only accept certificates it knows")
ap.add_argument("--bind", default="127.0.0.1")
ap.add_argument("--port", type=int, default=9001)
ap.add_argument("--name", default="iPad Uji")
ap.add_argument("--id", default="0123456789abcdef0123456789abcdef")
ap.add_argument("--seconds", type=float, default=20)
ap.add_argument("--code", default="", help="always this code")
ap.add_argument("--liar", action="store_true", help="shows one code and proves another")
ap.add_argument("--other-code", action="store_true", help="as somebody in the middle, who does not know the code")
ap.add_argument("--plugged", action="store_true")
ap.add_argument("--no-udp", action="store_true")
ap.add_argument("--slow", type=float, default=0, help="read at most this many Mbps from the network")
ap.add_argument("--state", default="", help="folder that keeps certificate and pairings between runs")
a = ap.parse_args()
os.makedirs(a.out, exist_ok=True)
state = a.state or a.out
os.makedirs(state, exist_ok=True)
T0 = time.time()
lock = threading.RLock()
rep = dict(events=[], problems=[], frames={}, gaps=[], udp=0, pairs=0, configs=0)
W, H = 2360, 1640


def note(what, **more):
    with lock:
        rep["events"].append([round(time.time() - T0, 3), what, more])
    print(json.dumps({"t": round(time.time() - T0, 3), "ev": what, **more}), flush=True)


def wrong(what):
    with lock:
        rep["problems"].append(what)
    print(json.dumps({"PROBLEM": what}), flush=True)


pem = f"{state}/pad.pem"
if not os.path.exists(pem):
    subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256", "-nodes", "-days", "9000",
                    "-subj", "/CN=iPad", "-keyout", pem, "-out", pem + ".crt"], check=True, capture_output=True)
    open(pem, "a").write(open(pem + ".crt").read())
own = hashlib.sha256(ssl.PEM_cert_to_DER_cert(open(pem + ".crt").read())).digest()
known_file = f"{state}/laptops.json"
known = set(json.load(open(known_file))) if os.path.exists(known_file) else set()


class S:
    page = False
    code = None
    fails = 0
    wifi = True
    plugged = a.plugged
    active = None
    links = []
    size = (W, H)
    last_frame = 0.0
    srv = None


def new_code():
    S.code = a.code or f"{secrets.randbelow(1000000):06d}"
    if S.page:
        note("code", code=S.code)


def dns(name):
    return b"".join(bytes([len(x)]) + x for x in name) + b"\0"


def bonjour():
    svc = (b"_blooddisplay" if a.adb else b"_ipaddisplay", b"_tcp", b"local")
    inst, host = (a.name.encode(),) + svc, (b"iPad-Uji", b"local")
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("", 5353))
    s.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, socket.inet_aton("224.0.0.251") + socket.inet_aton(a.bind))
    rr = lambda n, kind, data: dns(n) + struct.pack(">HHIH", kind, 0x8001 if kind != 12 else 1, 10, len(data)) + data
    txt = b"".join(bytes([len(x)]) + x for x in (b"v=1", b"id=" + a.id.encode()))
    while True:
        q, who = s.recvfrom(9000)
        if not S.wifi:
            continue
        at, n, out = 12, struct.unpack(">H", q[4:6])[0], []
        for _ in range(n):
            labels = []
            while q[at]:
                labels.append(q[at + 1:at + 1 + q[at]])
                at += 1 + q[at]
            kind = struct.unpack(">H", q[at + 1:at + 3])[0]
            at += 5
            name = tuple(labels)
            if name == svc and kind == 12:
                out.append(rr(svc, 12, dns(inst)))
            if name == inst and kind == 33:
                out.append(rr(inst, 33, struct.pack(">HHH", 0, 0, a.port) + dns(host)))
            if name == inst and kind == 16:
                out.append(rr(inst, 16, txt))
            if name == host and kind == 1:
                out.append(rr(host, 1, socket.inet_aton(a.bind)))
        if out:
            s.sendto(struct.pack(">HHHHHH", 0, 0x8400, 0, len(out), 0, 0) + b"".join(out), who)


def promise(role, i, bit, laptop, nonce):
    return hashlib.sha256(b"ipad-display pair 1\0" + role + bytes([i, bit]) + laptop + own + nonce).hexdigest()


class Link:
    def __init__(self, sock, way):
        self.sock, self.way, self.buf, self.gone = sock, way, b"", False
        self.wlock = threading.Lock()
        self.key = secrets.token_bytes(32)
        self.udp = None
        self.count = 0
        self.left = 0
        self.config = False
        self.welcomed = False
        self.mute = False
        self.heard = time.time()
        self.frames = 0
        self.laptop = b""
        self.id = a.id

    def send(self, **m):
        d = json.dumps(m).encode()
        with self.wlock:
            if self.mute:
                return
            try:
                self.sock.sendall(struct.pack(">I", len(d)) + d)
            except OSError:
                self.gone = True

    def frame(self, wait=60.0):
        """The next frame's payload; None when the other end has gone."""
        end = time.time() + wait
        while True:
            if len(self.buf) >= 4:
                n = struct.unpack(">I", self.buf[:4])[0]
                if len(self.buf) >= 4 + n:
                    p, self.buf = self.buf[4:4 + n], self.buf[4 + n:]
                    return p
            if time.time() > end:
                raise TimeoutError
            self.sock.settimeout(max(0.05, end - time.time()))
            try:
                d = self.sock.recv(65536)
            except (TimeoutError, ssl.SSLWantReadError):
                raise TimeoutError
            except OSError as e:
                return None
            if not d:
                return None
            self.buf += d
            if a.slow and self.way == "wifi":
                self.due = max(getattr(self, "due", 0), time.time() - 0.02) + len(d) * 8 / a.slow / 1e6
                time.sleep(max(0, self.due - time.time()))

    def close(self):
        self.gone = True
        with self.wlock:
            try:
                self.sock.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass

    def hello(self):
        w, h = S.size
        m = dict(type="hello", pixelsWide=w, pixelsHigh=h, scale=2, device="Android" if a.adb else "iPad", pv=3, displayMaxFrameRate=60,
                 videoCaps=[{"codec": "h264", "maxFrameRate": 60}])
        if self.way != "wifi":
            if S.wifi:
                m["id"] = self.id
        else:
            m["id"] = a.id
            if not a.no_udp:
                if not self.udp:
                    self.udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                    self.udp.bind((a.bind, 0))
                    threading.Thread(target=self.cursors, daemon=True).start()
                m["cursorPort"] = self.udp.getsockname()[1]
                m["cursorKey"] = base64.b64encode(self.key).decode()
        self.send(**m)

    def cursors(self):
        box = AESGCM(self.key) if a.adb else ChaCha20Poly1305(self.key)
        while not self.gone:
            r, _, _ = select.select([self.udp], [], [], 0.5)
            if not r:
                continue
            d = self.udp.recv(2000)
            n = struct.unpack(">Q", d[:8])[0]
            try:
                m = json.loads(box.decrypt(bytes(4) + d[:8], d[8:], None))
            except Exception:
                wrong("a cursor datagram that cannot be opened")
                continue
            if n <= self.count:
                wrong(f"cursor datagram {n} after {self.count}")
            if n == 1 or self.count == 0:
                if n != 1:
                    wrong(f"cursor datagrams begin at {n}")
                self.send(type="cursorAck")
            self.count = max(self.count, n)
            if m["type"] != "cursor":
                wrong(f"{m['type']} by UDP")
            if m.get("t", 0) <= self.left:
                wrong(f"a cursor datagram of the time {m.get('t')}, after {self.left}")
            self.left = m.get("t", 0)
            rep["udp"] += 1

    def pair(self, m):
        if not S.page:
            self.send(type="pairFailed", why="closed")
            return False
        code = int(S.code) if not a.other_code else (int(S.code) ^ 0b1000)
        new_code()
        note("pairStart", name=m["name"])
        self.send(type="pairReady")
        for i in range(20):
            bit = code >> i & 1
            c = json.loads(self.frame(5) or b'{"type":"end"}')
            if c["type"] == "pairFailed":
                note("laptop refused", round=i)
                return False
            if c["type"] != "pairCommit" or c["i"] != i:
                wrong(f"expected pairCommit {i}, got {c}")
                self.send(type="pairFailed", why="order")
                return False
            nonce = secrets.token_bytes(32)
            shown = bit ^ (1 if a.liar and i == 4 else 0)
            self.send(type="pairCommit", i=i, c=promise(b"P", i, shown, self.laptop, nonce))
            o = json.loads(self.frame(5) or b'{"type":"end"}')
            if o["type"] != "pairOpen" or o["i"] != i:
                if o["type"] != "end":
                    wrong(f"expected pairOpen {i}, got {o}")
                return False
            if not hmac.compare_digest(promise(b"L", i, bit, self.laptop, bytes.fromhex(o["n"])), c["c"]) and not a.other_code:
                note("wrong code", round=i)
                S.fails += 1
                if S.fails >= 5:
                    S.page = False
                self.send(type="pairFailed", why="code")
                return False
            self.send(type="pairOpen", i=i, n=nonce.hex())
        f = json.loads(self.frame(5) or b'{"type":"end"}')
        if f["type"] != "pairDone":
            note("no pairDone", got=f["type"])
            return False
        known.add(self.laptop.hex())
        json.dump(sorted(known), open(known_file, "w"))
        S.page = False
        S.fails = 0
        rep["pairs"] += 1
        note("paired")
        return True

    def run(self):
        try:
            self.serve()
        except TimeoutError:
            note("timeout", way=self.way)
        except Exception as e:
            wrong(f"{self.way}: {type(e).__name__} {e}")
        self.close()
        with lock:
            if self in S.links:
                S.links.remove(self)
            if S.active is self:
                S.active = None
        note("closed", way=self.way, was_active=self.config, frames=self.frames)
        try:
            self.sock.close()
        except OSError:
            pass

    def serve(self):
        if self.way == "wifi" and self.laptop.hex() not in known:
            self.send(type="pairingNeeded", open=S.page)
            if not S.page:
                return
            p = self.frame(20)
            if p is None:
                return
            m = json.loads(p)
            if m["type"] != "pairStart":
                wrong(f"{m['type']} before pairing")
                return
            if not self.pair(m):
                return
        with lock:
            S.links.append(self)
        note("link", way=self.way)
        self.hello()
        threading.Thread(target=self.pings, daemon=True).start()
        while not self.gone:
            p = self.frame(8)
            if p is None:
                return
            self.heard = time.time()
            if p[:1] == b"{" and b"\0" not in p[:200] and p[:7] == b'{"type"':
                m = json.loads(p)
                k = m["type"]
                if k == "welcome":
                    self.welcomed = True
                elif k == "streamConfig":
                    if not self.welcomed:
                        wrong("streamConfig before welcome")
                    rep["configs"] += 1
                    with lock:
                        old, S.active, self.config = S.active, self, True
                    self.first = True
                    note("screen", way=self.way, w=m["width"], h=m["height"])
                    if old and old is not self:
                        old.send(type="replaced")
                        old.close()
                elif k == "pairStart":
                    if not self.pair(m):
                        return
                    self.hello()
                elif k == "unpair":
                    known.discard(self.laptop.hex())
                    json.dump(sorted(known), open(known_file, "w"))
                    note("laptop unpaired")
                    return
                elif not self.config and k not in ("pong", "ping"):
                    wrong(f"{k} on a waiting connection")
            else:
                if S.active is not self:
                    continue
                now = time.time()
                if self.first:
                    body = p[p.find(b"\0\0\0\1"):]
                    if body[4] & 31 != 7:
                        wrong("the first picture is no key picture")
                    self.first = False
                    if S.last_frame:
                        rep["gaps"].append([self.way, round((now - S.last_frame) * 1000)])
                S.last_frame = now
                self.frames += 1
                rep["frames"][self.way] = rep["frames"].get(self.way, 0) + 1

    def pings(self):
        while not self.gone:
            self.send(type="ping", t=round(time.time() * 1000, 3))
            time.sleep(1)


def network():
    s = socket.create_server((a.bind, a.port))
    if a.slow:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 32768)
    while True:
        c, _ = s.accept()
        if not S.wifi:
            c.close()
            continue
        threading.Thread(target=greet, args=(c,), daemon=True).start()


def greet(c):
    try:
        c.settimeout(5)
        if not c.recv(1, socket.MSG_PEEK):  # by now the laptop has its certificate
            return
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.minimum_version = ssl.TLSVersion.TLSv1_3
        ctx.load_cert_chain(pem)
        ctx.load_verify_locations(a.laptop)
        ctx.verify_mode = ssl.CERT_REQUIRED
        ctx.verify_flags |= ssl.VERIFY_X509_PARTIAL_CHAIN
        t = ctx.wrap_socket(c, server_side=True)
    except (OSError, ssl.SSLError) as e:
        note("handshake failed", why=str(e))
        c.close()
        return
    l = Link(t, "wifi")
    l.laptop = hashlib.sha256(t.getpeercert(binary_form=True)).digest()
    l.run()


muxes = []


def cable():
    s = socket.socket(socket.AF_UNIX)
    if os.path.exists(a.socket):
        os.unlink(a.socket)
    s.bind(a.socket)
    s.listen(8)
    while True:
        c, _ = s.accept()
        threading.Thread(target=mux, args=(c,), daemon=True).start()


def reply(c, tag, obj):
    body = plistlib.dumps(obj)
    c.sendall(struct.pack("<IIII", 16 + len(body), 1, 8, tag) + body)


ATTACHED = {"DeviceID": 7, "MessageType": "Attached", "Properties": {"ConnectionType": "USB", "DeviceID": 7, "SerialNumber": "00008130-TEST"}}


def mux(c):
    def rx(n):
        b = b""
        while len(b) < n:
            d = c.recv(n - len(b))
            if not d:
                raise EOFError
            b += d
        return b
    try:
        while True:
            n, _, _, tag = struct.unpack("<IIII", rx(16))
            q = plistlib.loads(rx(n - 16))
            if q["MessageType"] == "Listen":
                reply(c, tag, {"MessageType": "Result", "Number": 0})
                if S.plugged:
                    reply(c, 0, ATTACHED)
                muxes.append(c)
            elif q["MessageType"] == "ListDevices":
                reply(c, tag, {"DeviceList": [ATTACHED] if S.plugged else []})
            elif q["MessageType"] == "Connect":
                reply(c, tag, {"MessageType": "Result", "Number": 0 if S.plugged else 2})
                if S.plugged:
                    Link(c, "cable").run()
                return
    except (EOFError, OSError):
        pass


SOCKET = "localabstract:com.kurob.blooddisplay"
trackers = []
forwards = {}
stranger = a.stranger.split(":") if a.stranger else ["", ""]


def adb_list():
    names = ([a.adb] if S.plugged else []) + ([stranger[0]] if stranger[0] else [])
    text = "".join(f"{n}\tdevice\n" for n in sorted(names)).encode()
    return b"%04x" % len(text) + text


def adb():
    s = socket.create_server(("127.0.0.1", 5037))
    while True:
        c, _ = s.accept()
        threading.Thread(target=adb_ask, args=(c,), daemon=True).start()


def adb_ask(c):
    ask = c.recv(int(c.recv(4, socket.MSG_WAITALL), 16), socket.MSG_WAITALL).decode()
    if ask == "host:track-devices":
        c.sendall(b"OKAY" + adb_list())
        trackers.append(c)
        return
    serial, _, what = ask.removeprefix("host-serial:").partition(":")
    if ask == "host:devices":
        c.sendall(b"OKAY" + adb_list())
    elif what == "list-forward":
        text = "".join(f"{n} tcp:{p} {SOCKET}\n" for n, p in forwards.items()).encode()
        c.sendall(b"OKAY%04x" % len(text) + text)
    elif what == f"forward:tcp:0;{SOCKET}":
        f = socket.create_server(("127.0.0.1", 0))
        forwards[serial] = f.getsockname()[1]
        threading.Thread(target=adb_forward, args=(f, serial), daemon=True).start()
        port = str(forwards[serial]).encode()
        c.sendall(b"OKAYOKAY%04x" % len(port) + port)
    else:
        wrong(f"adb was asked for {ask}")
        c.sendall(b"FAIL0000")
    c.close()


def adb_forward(f, serial):
    while True:
        c, _ = f.accept()
        # adb takes the connection first and finds out later that nobody is behind it.
        if a.old_app or (serial == a.adb and not S.plugged):
            c.close()
            continue
        l = Link(c, "cable")
        if serial == stranger[0]:
            l.id, l.way = stranger[1], "stranger"
        threading.Thread(target=l.run, daemon=True).start()


def adb_changed():
    for c in list(trackers):
        try:
            c.sendall(adb_list())
        except OSError:
            trackers.remove(c)
    if not S.plugged:
        forwards.pop(a.adb, None)


def do(m):
    what = m["do"]
    note("do " + what)
    ways = lambda w: [l for l in list(S.links) if l.way == w]
    if what == "plug":
        S.plugged = True
        for c in list(muxes):
            try:
                reply(c, 0, ATTACHED)
            except OSError:
                muxes.remove(c)
        adb_changed()
    elif what == "unplug":
        S.plugged = False
        adb_changed()
        for l in ways("cable"):
            l.close()
    elif what == "page":
        S.page, S.fails = True, 0
        new_code()
    elif what == "nopage":
        S.page = False
    elif what in ("wifi", "nowifi"):
        S.wifi = what == "wifi"
        if not S.wifi:
            for l in ways("wifi"):
                l.close()
    elif what == "drop":
        for l in ways("wifi"):
            l.close()
    elif what == "mute":
        for l in ways("cable"):
            l.mute = True
    elif what == "other":
        if S.active:
            S.active.send(type="replaced")
            S.active.close()
    elif what == "unpair":
        known.clear()
        json.dump([], open(known_file, "w"))
        for l in ways("wifi"):
            l.send(type="unpaired")
            l.close()
    elif what == "rotate":
        S.size = S.size[::-1]
        for l in list(S.links):
            l.hello()
    elif what == "touch":
        if S.active:
            S.active.send(type="touches", points=[{"id": 0, "phase": "down", "x": 0.5, "y": 0.5}])
    elif what == "circle":
        threading.Thread(target=circle, daemon=True).start()
    elif what == "quit":
        finish()


def circle():
    for step in range(360):
        if S.active:
            S.active.send(type="touch", phase="moved", x=0.5 + 0.3 * math.cos(step / 30), y=0.5 + 0.3 * math.sin(step / 30))
        time.sleep(1 / 120)


def finish():
    json.dump(rep, open(f"{a.out}/report.json", "w"), indent=1)
    print(json.dumps({k: v for k, v in rep.items() if k != "events"}), flush=True)
    os._exit(1 if rep["problems"] else 0)


def orders():
    for line in sys.stdin:
        if line.strip():
            do(json.loads(line))


new_code()
for f in (bonjour, network) + ((cable,) if a.socket and not a.adb else ()) + ((adb,) if a.adb else ()) + (() if a.plan else (orders,)):
    threading.Thread(target=f, daemon=True).start()
plan = [json.loads(l) for l in open(a.plan) if l.strip()] if a.plan else []
while time.time() - T0 < a.seconds:
    while plan and time.time() - T0 >= plan[0]["at"]:
        do(plan.pop(0))
    time.sleep(0.02)
finish()
