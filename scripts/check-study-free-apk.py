"""Fail a build if study assets leak into the APK."""
import re
import sys
from zipfile import ZipFile

with ZipFile(sys.argv[1]) as apk:
    leaked = [name for name in apk.namelist() if re.match(
        r"^assets/(toacs(?:[-/]|\.json$)|ecg/|xray/|skull/|spine/|hands/|brainct/|chestct/|hepatobiliaryct/|renalct/|spinemri/|brainmri/|instruments/|tbradiology/|mcqs?(?:[-/.]|$))", name, re.I
    ) or name.rsplit("/", 1)[-1].casefold() == "cardiovascular.html"]
if leaked:
    sys.exit(f"Study material found in APK: {', '.join(leaked)}")
print("APK contains no exam station JSON, ECGs, X-rays, MCQ assets or the private short-cases chapter")
