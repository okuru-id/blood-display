#!/usr/bin/env python3
"""Memeriksa bahwa setiap teks app punya terjemahan Indonesia, dan keduanya ikut masuk ke app.

Teksnya dicari oleh Xcode sendiri, jadi teks baru yang lupa diterjemahkan ketahuan di sini.
Pakai, dari folder ios: uji_terjemahan.py APP
"""
import pathlib
import plistlib
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

app = pathlib.Path(sys.argv[1])
folder = tempfile.mkdtemp()
done = subprocess.run(["xcodebuild", "-exportLocalizations", "-project", "IpadDisplay.xcodeproj", "-localizationPath", folder,
                       "-exportLanguage", "id", "CODE_SIGNING_ALLOWED=NO"], capture_output=True, text=True)
if done.returncode:
    sys.exit((done.stdout + done.stderr)[-6000:])
xliff = next(pathlib.Path(folder).glob("id.xcloc/Localized Contents/*.xliff"))
wrong, seen = [], set()
slots = lambda text: sorted(re.sub(r"\d+\$", "", m) for m in re.findall(r"%(?:\d+\$)?(?:@|l*[du]|\.?\d*f)", text))
N = "{urn:oasis:names:tc:xliff:document:1.2}"
for file in ET.parse(xliff).getroot().iter(N + "file"):
    if "UjiSentuhan" in file.get("original"):
        continue
    for unit in file.iter(N + "trans-unit"):
        key, source, target = unit.get("id"), unit.findtext(N + "source") or "", unit.findtext(N + "target") or ""
        seen.add(key)
        # Nama app sama di kedua bahasa, dan tidak ditulis di katalog.
        if key in ("CFBundleName", "CFBundleDisplayName") or key.strip("%@ 1$") == "":
            continue
        if not target:
            wrong.append(f"belum diterjemahkan: {key}")
        elif slots(source) != slots(target):
            wrong.append(f"isiannya beda: {source} / {target}")


def table(language, name):
    path = app / f"{language}.lproj" / f"{name}.strings"
    return plistlib.loads(path.read_bytes()) if path.exists() else {}


for name in ("Localizable", "InfoPlist"):
    en, id_ = table("en", name), table("id", name)
    print(f"{name}: {len(en)} teks Inggris, {len(id_)} Indonesia di dalam app")
    if not en or set(en) != set(id_):
        wrong.append(f"{name} di dalam app tidak sama: {sorted(set(en) ^ set(id_))}")
    wrong += [f"tidak dipakai lagi: {key}" for key in sorted(set(en) - seen)]
info = plistlib.loads((app / "Info.plist").read_bytes())
if info.get("CFBundleDevelopmentRegion") != "en":
    wrong.append(f"bahasa cadangannya {info.get('CFBundleDevelopmentRegion')}, seharusnya en")
print(f"{len(seen)} teks diperiksa, {len(wrong)} salah" + "".join(f"\n  {w}" for w in wrong))
sys.exit(bool(wrong))
