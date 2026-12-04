"""Fail a build if study assets leak into the APK."""
import re
import sys
from zipfile import ZipFile

with ZipFile(sys.argv[1]) as apk:
    leaked = [name for name in apk.namelist() if re.match(
        r"^assets/(toacs(?:[-/]|\.json$)|ecg/|xray/|skull/|spine/|hands/|brainct/|chestct/|hepatobiliaryct/|renalct/|spinemri/|brainmri/|instruments/|tbradiology/|mcqs?(?:[-/.]|$))", name, re.I
    ) or name.rsplit("/", 1)[-1].casefold() in {
        "cardiovascular.html", "respiratory.html", "abdomen.html", "haematology.html",
        "endocrinology.html", "nephrology.html", "neurology.html", "rheumatology.html",
        "eye.html", "dermatology.html", "miscellaneous.html", "data-interpretation.html", "imaging.html",
        "general-examination.html", "ecg-foundations.html", "ecg-tracings.html", "pictures.html", "instruments.html",
        "system-hepatobiliary.html", "system-gastrointestinal.html", "system-peripheral-vascular.html",
        "system-lymphatic.html", "system-neuromuscular.html", "system-pleural.html", "system-valvular.html",
        "system-thyroid.html", "system-renal-urinary.html", "system-retinal.html", "short-case-topics.json",
        "system-congenital-heart.html", "system-rhythm-conduction.html", "system-obstructive-airways.html",
        "system-anaemia-marrow.html", "system-pituitary-adrenal.html", "system-diabetes.html",
        "system-cranial-nerves.html", "system-movement-ataxia.html", "system-inflammatory-arthritis.html",
        "system-inflammatory-skin.html",
    }]
if leaked:
    sys.exit(f"Study material found in APK: {', '.join(leaked)}")
print("APK contains no exam station JSON, ECGs, X-rays, MCQ assets or private short-cases chapters")
