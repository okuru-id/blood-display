#!/usr/bin/env python3
"""Menggambar ikon app: layar laptop yang berlanjut ke iPad, dengan penunjuk mouse yang menyeberang.

Pakai: buat_ikon.py HASIL.png   (butuh Pillow)
"""
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

N = 1024
S = 4  # digambar 4 kali lebih besar, lalu diperkecil supaya tepinya halus
W = N * S


def gradient(size, a, b, angle=(1, 1)):
    """Peralihan warna dari kiri atas ke kanan bawah."""
    small = 256
    im = Image.new("RGB", (small, small))
    total = angle[0] + angle[1]
    im.putdata([
        tuple(round(p + (q - p) * (x * angle[0] + y * angle[1]) / (total * (small - 1))) for p, q in zip(a, b))
        for y in range(small) for x in range(small)
    ])
    return im.resize(size, Image.BICUBIC)


def rounded(box, radius):
    mask = Image.new("L", (W, W), 0)
    ImageDraw.Draw(mask).rounded_rectangle([v * S for v in box], radius * S, fill=255)
    return mask


def shadow(canvas, mask, dy, blur, strength):
    soft = ImageChops.offset(mask, 0, dy * S).filter(ImageFilter.GaussianBlur(blur * S))
    canvas.paste((8, 14, 48), (0, 0), soft.point(lambda v: v * strength // 255))


icon = gradient((W, W), (88, 196, 250), (72, 58, 214))

# Laptop di belakang: layar gelap yang tampak sebagian.
laptop = rounded((120, 250, 640, 610), 34)
shadow(icon, laptop, 18, 26, 90)
icon.paste((28, 34, 58), (0, 0), laptop)
icon.paste(gradient((W, W), (52, 70, 130), (34, 42, 92)), (0, 0), rounded((146, 276, 614, 584), 14))
base = rounded((70, 610, 640, 652), 20)
icon.paste((214, 222, 240), (0, 0), base)

# iPad di depan.
ipad = rounded((430, 316, 930, 756), 58)
shadow(icon, ipad, 26, 34, 120)
icon.paste((248, 250, 255), (0, 0), ipad)
icon.paste(gradient((W, W), (120, 222, 255), (92, 96, 238)), (0, 0), rounded((462, 348, 898, 724), 30))

# Penunjuk mouse, di garis tepi antara keduanya.
arrow = [(0, 0), (0, 236), (55, 184), (92, 270), (136, 251), (100, 167), (176, 163)]
at = (560, 428)
points = [((at[0] + x) * S, (at[1] + y) * S) for x, y in arrow]
mask = Image.new("L", (W, W), 0)
draw = ImageDraw.Draw(mask)
draw.polygon(points, fill=255)
draw.line(points + points[:2], fill=255, width=26 * S, joint="curve")
shadow(icon, mask, 10, 14, 110)
icon.paste((255, 255, 255), (0, 0), mask)
inner = Image.new("L", (W, W), 0)
ImageDraw.Draw(inner).polygon(points, fill=255)
icon.paste((24, 30, 62), (0, 0), inner)

icon.resize((N, N), Image.LANCZOS).save(sys.argv[1], optimize=True)
