"""Fail a build if study assets leak into the APK."""
import re
import sys
from zipfile import ZipFile

with ZipFile(sys.argv[1]) as apk:
    leaked = [name for name in apk.namelist() if re.match(
        r"^assets/(toacs(?:[-/]|\.json$)|tips[a-z]+/|ecg/|xray/|skull/|spine/|hands/|brainct/|chestct/|hepatobiliaryct/|renalct/|spinemri/|brainmri/|instruments/|tbradiology/|mcqs?(?:[-/.]|$))", name, re.I
    ) or name.rsplit("/", 1)[-1].casefold() in {
        "haem-v1.json", "haem-v1.sql", "emerg-v1.json", "emerg-v1.sql", "neph-v1.json", "neph-v1.sql", "pulm-v1.json", "pulm-v1.sql", "endo-v1.json", "endo-v1.sql", "gastro-v1.json", "gastro-v1.sql", "hep-v1.json", "hep-v1.sql", "neuro-v1.json", "neuro-v1.sql", "cardio-v1.json", "cardio-v1.sql", "rheum-v1.json", "rheum-v1.sql", "images.data", "foils.txt", "cases.txt", "special.json",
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
        "system-examination-foundations.html", "system-myocardial-pericardial.html", "system-lung-parenchyma.html",
        "system-thoracic-imaging.html", "system-abdominal-findings.html", "system-haemostasis.html",
        "system-central-neurology.html", "system-autoimmune-vasculitis.html", "system-bone-joint.html",
        "system-genetic-endocrine.html", "system-skin-infections.html", "system-skin-hair.html",
        "system-head-neck-signs.html", "system-ecg-interpretation.html", "system-csf-imaging.html",
        "system-bedside-instruments.html",
    }]
if leaked:
    sys.exit(f"Study material found in APK: {', '.join(leaked)}")
print("APK contains no exam station JSON, ECGs, X-rays, MCQ assets or private short-cases chapters")
