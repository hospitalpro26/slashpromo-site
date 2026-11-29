"""Recover the reviewed X-ray sources from the verified Slashview 0.12.11 APK."""
import hashlib
from pathlib import Path
import re
import sys
from zipfile import ZipFile

apk = Path(sys.argv[1])
with apk.open("rb") as source:
    digest = hashlib.file_digest(source, "sha256").hexdigest()
if digest != "f6a4be68f1d7fdf6b611cf4c8a83063a245d9b83e3f98c5f31dcd4121ec1dbff":
    sys.exit("X-ray source APK differs from the approved release")

output = Path("android/app/src/main/assets")
with ZipFile(apk) as archive:
    images = [name for name in archive.namelist() if re.fullmatch(
        r"assets/xray/[a-zA-Z0-9_-]+\.(png|jpg|webp)", name
    )]
    if len(images) != 30 or len(set(images)) != len(images):
        sys.exit("Expected 30 reviewed radiographs in the source APK")
    for name in ["assets/toacs-xray.json", *images]:
        path = output / name.removeprefix("assets/")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(archive.read(name))
