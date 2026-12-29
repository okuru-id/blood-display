#!/usr/bin/env python3
"""Stand-in for usbmuxd and the OpenDisplay iPad app, for tests without an iPad.

Listens on a Unix socket like usbmuxd, answers ListDevices and Connect, then
speaks the receiver's side of the OpenDisplay protocol. Video goes to a file
that ffmpeg can decode; everything else is summarised as JSON at the end.
"""
import argparse, base64, json, os, plistlib, select, socket, struct, sys, threading, time

ap = argparse.ArgumentParser()
ap.add_argument("--socket", required=True)
ap.add_argument("--out", required=True, help="folder for video.h264, cursor.png and report.json")
ap.add_argument("--size", default="2360x1640")
ap.add_argument("--seconds", type=float, default=8)
ap.add_argument("--play", help="JSON lines to send, each with \"at\" in seconds; \"at\" alone with \"cut\" breaks the connection")
ap.add_argument("--touch", action="store_true", help="drag a finger in a circle")
ap.add_argument("--rotate-at", type=float, default=0)
ap.add_argument("--slow", type=float, default=0, help="read at most this many Mbps")
ap.add_argument("--sessions", type=int, default=1, help="serve this many connections, one after another")
ap.add_argument("--app-closed", action="store_true")
ap.add_argument("--hang", action="store_true", help="accept and never answer")
ap.add_argument("--tcp", action="store_true", help="listen on --bind port 9000 as over Wi-Fi, with no cable")
ap.add_argument("--bind", default="127.0.0.1")
ap.add_argument("--bonjour", default="", help="answer mDNS questions under this name")
ap.add_argument("--no-udp", action="store_true", help="offer no cursor port")
ap.add_argument("--deaf-udp", action="store_true", help="offer a cursor port and never confirm it")
ap.add_argument("--drop-at", type=float, default=0, help="cut the connection once after this long, then listen again")
ap.add_argument("--cable-at", type=float, default=0, help="with --tcp: let a cable appear after this long")
a = ap.parse_args()
W, H = map(int, a.size.split("x"))
os.makedirs(a.out, exist_ok=True)
if os.path.exists(a.socket):
    os.unlink(a.socket)
if a.tcp:
    srv = socket.create_server((a.bind, 9000))
else:
    srv = socket.socket(socket.AF_UNIX)
    srv.bind(a.socket)
srv.listen(8)
udp = None
if a.tcp and not a.no_udp:
    udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    udp.bind((a.bind, 9001))


def dns(name):
    return b"".join(bytes([len(x)]) + x for x in name) + b"\0"


def bonjour():
    """Answers like an Apple device: the pointer first, everything else only when asked for."""
    svc = (b"_opensidecar", b"_tcp", b"local")
    inst, host = (a.bonjour.encode(),) + svc, (b"Uji-iPad", b"local")
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("", 5353))
    s.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, socket.inet_aton("224.0.0.251") + socket.inet_aton(a.bind))
    rr = lambda name, kind, data: dns(name) + struct.pack(">HHIH", kind, 0x8001 if kind != 12 else 1, 10, len(data)) + data
    while True:
        q, who = s.recvfrom(9000)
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
                out.append(rr(inst, 33, struct.pack(">HHH", 0, 0, 9000) + dns(host)))
                out.append(rr(inst, 16, b"\x07id=TEST\x04pv=3"))
            if name == host and kind == 1:
                out.append(rr(host, 1, socket.inet_aton(a.bind)))
        if out:
            s.sendto(struct.pack(">HHHHHH", 0, 0x8400, 0, len(out), 0, 0) + b"".join(out), who)


if a.bonjour:
    threading.Thread(target=bonjour, daemon=True).start()


cabled_app = []


def late_cable():
    """A usbmuxd that appears later, announces a device, and leads to the same app."""
    time.sleep(a.cable_at)
    m = socket.socket(socket.AF_UNIX)
    m.bind(a.socket)
    m.listen(8)
    while True:
        c, _ = m.accept()

        def serve(c):
            try:
                if mux(c):
                    cabled_app.append(c)
            except (EOFError, OSError):
                c.close()

        threading.Thread(target=serve, args=(c,), daemon=True).start()


def rx(c, n):
    b = b""
    while len(b) < n:
        d = c.recv(n - len(b))
        if not d:
            raise EOFError
        b += d
    return b


def plist_reply(c, tag, obj):
    body = plistlib.dumps(obj)
    c.sendall(struct.pack("<IIII", 16 + len(body), 1, 8, tag) + body)


def mux(c):
    """True when the connection became a pipe to the app."""
    while True:
        n, _, _, tag = struct.unpack("<IIII", rx(c, 16))
        req = plistlib.loads(rx(c, n - 16))
        if req["MessageType"] == "Listen":
            plist_reply(c, tag, {"MessageType": "Result", "Number": 0})
            plist_reply(c, 0, {"DeviceID": 7, "MessageType": "Attached", "Properties": {
                "ConnectionType": "USB", "DeviceID": 7, "SerialNumber": "00008130-TEST"}})
        elif req["MessageType"] == "ListDevices":
            props = lambda i, k, s: {"DeviceID": i, "MessageType": "Attached", "Properties": {
                "ConnectionType": k, "DeviceID": i, "SerialNumber": s}}
            plist_reply(c, tag, {"DeviceList": [props(4, "Network", "NETWORK"), props(7, "USB", "00008130-TEST")]})
        elif req["MessageType"] == "Connect":
            assert req["DeviceID"] == 7 and req["PortNumber"] == socket.htons(9000), req
            plist_reply(c, tag, {"MessageType": "Result", "Number": 3 if a.app_closed else 0})
            return not a.app_closed


def hello(w, h):
    return {"type": "hello", "pixelsWide": w, "pixelsHigh": h, "scale": 2, "device": "iPad", "id": "test", "pv": 3,
            "displayMaxFrameRate": 60, "panel": {"pixelsWide": w, "pixelsHigh": h, "scale": 2},
            "videoCaps": [{"codec": "h264", "maxFrameRate": 60}, {"codec": "hevc", "maxFrameRate": 60}], **({} if a.no_udp else {"cursorPort": 9001})}


rep = dict(frames=0, video_bytes=0, latency_ms=[], cursors=[], cursor_times=[], sprites=0, types={}, configs=[], pongs=0, problems=[], frame_times=[], keyframes=0)
rep.update(links=[], udp=0, udp_old=0, tcp_after_ack=0)
links = 0


def cursor(m, arrived, by_udp):
    global seq, flow
    if "s" in m:
        if by_udp and flow is None:
            flow, seq = True, 0
            if not a.deaf_udp:
                send({"type": "cursorAck"})
        if m["s"] <= seq:
            rep["udp_old"] += 1
            return
        seq = m["s"]
    if by_udp:
        rep["udp"] += 1
    elif flow and "s" in m:
        rep["tcp_after_ack"] += 1
    rep["cursors"].append([m["v"], m.get("x"), m.get("y")])
    rep["cursor_times"].append(arrived - t0)


if a.cable_at:
    threading.Thread(target=late_cable, daemon=True).start()
end = time.time() + a.seconds + 30
while time.time() < end:
    cabled = not a.tcp
    if cabled_app:
        c, cabled = cabled_app.pop(), True
    elif select.select([srv], [], [], 0.2)[0]:
        c, _ = srv.accept()
    else:
        continue
    if a.hang:
        time.sleep(a.seconds)
        break
    try:
        if not a.tcp and not mux(c):
            c.close()
            continue
    except EOFError:
        c.close()
        continue
    send = lambda o: c.sendall(struct.pack(">I", len(json.dumps(o))) + json.dumps(o).encode())
    send(hello(W, H))
    links += 1
    rep["links"].append("cable" if cabled else "network")
    video = open(f"{a.out}/video{'' if links == 1 else links}.h264", "wb")
    buf = bytearray()
    t0 = time.time()
    seq, flow = 0, None
    play = [json.loads(l) for l in open(a.play)] if a.play and links == 1 else []
    stop, next_ping, next_touch, step, rotated = t0 + a.seconds, t0, t0 + 2.0, 0, False
    budget_t, budget = time.time(), 0.0
    c.setblocking(True)
    import math
    while time.time() < stop:
        now = time.time()
        if now >= next_ping:
            send({"type": "ping", "t": round(now * 1000, 3)})
            next_ping = now + 2
        if a.touch and now >= next_touch:
            x, y = 0.5 + 0.3 * math.cos(step / 30), 0.5 + 0.3 * math.sin(step / 30)
            send({"type": "touch", "phase": "moved", "x": x, "y": y})
            step += 1
            next_touch += 1 / 120
        cut = False
        while play and now - t0 >= play[0]["at"]:
            m = play.pop(0)
            del m["at"]
            if m.get("cut"):
                cut = True
                break
            send(m)
        if cut:
            break
        if a.rotate_at and not rotated and now - t0 > a.rotate_at:
            rotated = True
            video.close()
            video = open(f"{a.out}/video-rotated.h264", "wb")
            send(hello(H, W))
        if a.drop_at and links == 1 and now - t0 > a.drop_at:
            break
        r, _, _ = select.select([c] + ([udp] if udp else []), [], [], 0.004)
        if udp in r:
            cursor(json.loads(udp.recv(2000)), time.time(), True)
        if c not in r:
            continue
        want = 65536
        if a.slow:
            budget = min(budget + (now - budget_t) * a.slow * 125000, 65536)
            budget_t = now
            want = int(budget)
            if want < 1000:
                time.sleep(0.002)
                continue
        try:
            d = c.recv(want)
        except ConnectionResetError:
            break
        budget -= len(d)
        if not d:
            break
        buf += d
        while len(buf) >= 4:
            n = struct.unpack(">I", buf[:4])[0]
            if len(buf) < 4 + n:
                break
            p = bytes(buf[4:4 + n])
            del buf[:4 + n]
            arrived = time.time()
            if n < 32768 and p[:1] == b"{" and b"\0" not in p:
                m = json.loads(p)
                rep["types"][m["type"]] = rep["types"].get(m["type"], 0) + 1
                if m["type"] == "cursor":
                    cursor(m, arrived, False)
                elif m["type"] == "cursorImg":
                    open(f"{a.out}/cursor.png", "wb").write(base64.b64decode(m["png"], validate=True))
                    rep["sprites"] += 1
                    rep["sprite"] = {k: m[k] for k in ("nw", "nh", "ax", "ay")}
                elif m["type"] == "streamConfig":
                    rep["configs"].append(m)
                elif m["type"] == "pong":
                    assert isinstance(m["t"], (int, float)) and isinstance(m["mt"], (int, float))
                    rep["pongs"] += 1
            else:
                k = p.find(b"\0\0\0\1")
                if k < 0:
                    rep["problems"].append("video frame without a 4-byte start code")
                    continue
                body = p[k:]
                short = body.count(b"\0\0\1") - body.count(b"\0\0\0\1")
                if short:
                    rep["problems"].append(f"{short} start codes of 3 bytes in frame {rep['frames']}")
                if k:
                    rep["latency_ms"].append(arrived * 1000 - json.loads(p[:k])["cap"])
                rep["frames"] += 1
                rep["frame_times"].append(arrived - t0)
                rep["video_bytes"] += n - k
                if p[k + 4] & 31 in (7,):
                    rep["keyframes"] += 1
                elif rep["frames"] == 1:
                    rep["problems"].append("first frame has no SPS")
                if a.__dict__["rotate_at"] and rotated and rep["configs"][-1]["width"] != H:
                    continue
                video.write(p[k:])
    c.close()
    video.close()
    if (a.drop_at and links == 1) or (a.cable_at and links == 1) or links < a.sessions:
        continue
    break
lat = sorted(rep.pop("latency_ms"))
ct, ft = rep.pop("cursor_times"), rep.pop("frame_times")
cur = rep.pop("cursors")
gaps = sorted(b - x for x, b in zip(ct, ct[1:]))
rep["latency_p50_p95_ms"] = [round(lat[len(lat) // 2], 1), round(lat[len(lat) * 95 // 100], 1)] if lat else None
iv = [round((b - x) * 1000, 2) for x, b in zip(ft, ft[1:]) if b - x < 0.1]
rep["frame_gap_p50_p95_ms"] = [sorted(iv)[len(iv) // 2], sorted(iv)[len(iv) * 95 // 100]] if iv else None
rep["frame_gaps_off_beat"] = f"{sum(abs(x - 16.67) > 4 for x in iv)}/{len(iv)}"
rep["cursor_messages"] = len(cur)
rep["cursor_distinct"] = len({tuple(x) for x in cur})
rep["cursor_gap_p50_p95_ms"] = [round(gaps[len(gaps) // 2] * 1000, 1), round(gaps[len(gaps) * 95 // 100] * 1000, 1)] if gaps else None
rep["cursor_last"] = cur[-1] if cur else None
json.dump(rep, open(f"{a.out}/report.json", "w"), indent=1)
print(json.dumps(rep, indent=1))
