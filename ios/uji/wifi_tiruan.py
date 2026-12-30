"""Laptop yang menyambung lewat Wi-Fi, untuk uji app di simulator: TLS, pemasangan, dan kursor UDP.

Memakai OpenSSL dari Python, pustaka yang sama dengan program Linux.
"""
import base64
import hashlib
import json
import os
import select
import socket
import ssl
import struct
import subprocess
import threading
import time

from laptop_tiruan import Laptop

PORT = 9001


def der(tag, *parts):
    body = b"".join(parts)
    size = bytes([len(body)]) if len(body) < 128 else bytes([129, len(body)]) if len(body) < 256 else b"\x82" + struct.pack(">H", len(body))
    return bytes([tag]) + size + body


class Certificate:
    """Bentuknya sama dengan buatan program Linux: X.509 v3, P-256, tanpa ekstensi apa pun."""

    def __init__(self, folder, name):
        self.key, self.pem = f"{folder}/{name}.key", f"{folder}/{name}.pem"
        subprocess.run(["openssl", "ecparam", "-name", "prime256v1", "-genkey", "-noout", "-out", self.key], check=True)
        public = subprocess.run(["openssl", "ec", "-in", self.key, "-pubout", "-outform", "DER"], check=True, capture_output=True).stdout
        algorithm = der(0x30, bytes.fromhex("06082a8648ce3d040302"))
        who = der(0x30, der(0x31, der(0x30, bytes.fromhex("0603550403"), der(0x0C, b"Blood Display"))))
        serial = der(2, bytes([0x40]) + os.urandom(15))
        body = der(0x30, der(0xA0, der(2, b"\2")), serial, algorithm, who,
                   der(0x30, der(0x17, b"261201000000Z"), der(0x18, b"20510101000000Z")), who, public)
        signature = subprocess.run(["openssl", "dgst", "-sha256", "-sign", self.key], input=body, check=True, capture_output=True).stdout
        open(self.pem, "w").write(ssl.DER_cert_to_PEM_cert(der(0x30, body, algorithm, der(3, b"\0", signature))))
        self.print = hashlib.sha256(ssl.PEM_cert_to_DER_cert(open(self.pem).read())).digest()


class Line:
    """Satu soket TLS untuk dua utas: OpenSSL tidak boleh membaca dan menulis bersamaan."""

    def __init__(self, certificate, newest=ssl.TLSVersion.TLSv1_3, port=PORT):
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        context.check_hostname, context.verify_mode = False, ssl.CERT_NONE
        context.minimum_version = min(newest, ssl.TLSVersion.TLSv1_3)
        context.maximum_version = newest
        if certificate:
            context.load_cert_chain(certificate.pem, certificate.key)
        raw = socket.create_connection(("127.0.0.1", port), 5)
        raw.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.s = context.wrap_socket(raw)
        self.print = hashlib.sha256(self.s.getpeercert(True)).digest()
        self.version = self.s.version()
        self.s.setblocking(False)
        self.lock = threading.Lock()

    def recv(self, size):
        while True:
            with self.lock:
                if self.s.fileno() < 0:
                    return b""
                try:
                    return self.s.recv(size)
                except ssl.SSLWantReadError:
                    pass
                except ssl.SSLError as e:
                    raise OSError(str(e))
            select.select([self.s], [], [], 0.05)

    def sendall(self, data):
        view = memoryview(data)
        while view:
            with self.lock:
                try:
                    view = view[self.s.send(view):]
                    continue
                except (ssl.SSLWantWriteError, ssl.SSLWantReadError):
                    pass
            select.select([], [self.s], [], 0.05)

    def settimeout(self, _):
        pass

    def setsockopt(self, *a):
        self.s.setsockopt(*a)

    def close(self):
        with self.lock:
            self.s.close()


def wifi_laptop(certificate, wait=15):
    end = time.time() + wait
    while True:
        try:
            line = Line(certificate)
            break
        except OSError:
            if time.time() > end:
                raise
            time.sleep(0.3)
    return Laptop(line=line)


def promise(role, i, bit, laptop, pad, nonce):
    return hashlib.sha256(b"ipad-display pair 1\0" + role + bytes([i, bit]) + laptop + pad + nonce).hexdigest()


def pair(laptop, code, own, name="Laptop uji", pad=None):
    """Sisi laptop dari pemasangan. Hasilnya pesan `hello`, atau alasan gagalnya."""
    pad = pad or laptop.s.print
    seen = len(laptop.got)

    def answer(kind):
        nonlocal seen
        end = time.time() + 5
        while time.time() < end:
            while len(laptop.got) > seen:
                m = laptop.got[seen]
                seen += 1
                if m["type"] in (kind, "pairFailed"):
                    return m
            if laptop.closed and len(laptop.got) == seen:
                return {"type": "pairFailed", "why": "tertutup"}
            time.sleep(0.002)
        return {"type": "pairFailed", "why": "diam"}

    laptop.send({"type": "pairStart", "v": 1, "name": name})
    if (m := answer("pairReady"))["type"] == "pairFailed":
        return m["why"]
    for i in range(20):
        bit, nonce = code >> i & 1, os.urandom(32)
        laptop.send({"type": "pairCommit", "i": i, "c": promise(b"L", i, bit, own, pad, nonce)})
        theirs = answer("pairCommit")
        if theirs["type"] == "pairFailed":
            return theirs["why"]
        laptop.send({"type": "pairOpen", "i": i, "n": nonce.hex()})
        opened = answer("pairOpen")
        if opened["type"] == "pairFailed":
            return opened["why"]
        if theirs["i"] != i or opened["i"] != i or promise(b"P", i, bit, own, pad, bytes.fromhex(opened["n"])) != theirs["c"]:
            laptop.send({"type": "pairFailed", "why": "code"})
            return "iPad salah"
    laptop.send({"type": "pairDone"})
    return answer("hello")


# ChaCha20-Poly1305 (RFC 8439), supaya mesin uji tidak perlu memasang apa pun.

def _block(key, counter, nonce):
    state = list(struct.unpack("<16I", b"expand 32-byte k" + key + struct.pack("<I", counter) + nonce))
    x = state[:]

    def quarter(a, b, c, d):
        for p, q, r, by in ((a, b, d, 16), (c, d, b, 12), (a, b, d, 8), (c, d, b, 7)):
            x[p] = (x[p] + x[q]) & 0xFFFFFFFF
            v = x[r] ^ x[p]
            x[r] = (v << by | v >> 32 - by) & 0xFFFFFFFF

    for _ in range(10):
        for q in ((0, 4, 8, 12), (1, 5, 9, 13), (2, 6, 10, 14), (3, 7, 11, 15), (0, 5, 10, 15), (1, 6, 11, 12), (2, 7, 8, 13), (3, 4, 9, 14)):
            quarter(*q)
    return struct.pack("<16I", *((a + b) & 0xFFFFFFFF for a, b in zip(x, state)))


def seal(key, nonce, text, extra=b""):
    stream = b"".join(_block(key, 1 + i, nonce) for i in range((len(text) + 63) // 64))
    out = bytes(a ^ b for a, b in zip(text, stream))
    one = _block(key, 0, nonce)
    r = int.from_bytes(one[:16], "little") & 0x0FFFFFFC0FFFFFFC0FFFFFFC0FFFFFFF
    pad = lambda d: d + b"\0" * (-len(d) % 16)
    data, total = pad(extra) + pad(out) + struct.pack("<QQ", len(extra), len(out)), 0
    for i in range(0, len(data), 16):
        total = (total + int.from_bytes(data[i:i + 16] + b"\1", "little")) * r % ((1 << 130) - 5)
    return out + ((total + int.from_bytes(one[16:32], "little")) & (1 << 128) - 1).to_bytes(16, "little")


class CursorPath:
    def __init__(self, hello):
        self.key, self.to = base64.b64decode(hello["cursorKey"]), ("127.0.0.1", hello["cursorPort"])
        self.s, self.count = socket.socket(socket.AF_INET, socket.SOCK_DGRAM), 0

    def send(self, x, y, count=None, key=None):
        if count is None:
            self.count += 1
            count = self.count
        head = struct.pack(">Q", count)
        text = json.dumps({"type": "cursor", "x": x, "y": y, "v": 1, "s": count}).encode()
        self.s.sendto(head + seal(key or self.key, b"\0" * 4 + head, text), self.to)


if __name__ == "__main__":
    # Contoh dari RFC 8439 bagian 2.8.2.
    text = b"Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it."
    out = seal(bytes(range(0x80, 0xA0)), bytes.fromhex("070000004041424344454647"), text, bytes.fromhex("50515253c0c1c2c3c4c5c6c7"))
    assert out[-16:].hex() == "1ae10b594f09e26a7e902ecbd0600691" and out[:4].hex() == "d31a8d34"
    assert promise(b"L", 6, 1, b"\x11" * 32, b"\x22" * 32, b"\x33" * 32).startswith("4d854d56e5094913")
    print("LULUS  sandi dan janji di sisi uji")
