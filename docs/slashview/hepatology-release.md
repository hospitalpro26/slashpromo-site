# Slashview 0.14.0 — Hepatology

Exam → Hepatology adds 25 core subject areas in four groups, with a separate mixed exam and guideline desk. Each subject is an independent offline download. Existing FCPS and TB packs remain separate.

## Inventory

- Hepatitis A: 25 original MCQs.
- Hepatitis B, C, D and E: 50 original MCQs each.
- Twenty other banks: 25 original MCQs each (HCC, transplantation, biopsy, TIPS, ascites, varices, HE, AIH, PBC, PSC, MASLD/MASH, alcohol-associated disease, Wilson, haemochromatosis, DILI, ALF, HRS, SBP, cirrhosis and vascular liver disease).
- Total: 725 unique MCQs with four choices and explanations.
- Mixed exam: 100 questions curated from those banks, four per subject. These are explicitly not counted as additional unique questions.
- Seven separate learning cards per subject: 175 cards with reveal answers and fact-selection games. Viral hepatitis has dedicated pregnancy and treatment cards.

## Study and downloads

Royal-blue/teal hub, grouped subject cards, per-topic progress, search, bookmarks, randomized practice, incorrect/unanswered filters and last-item resume. Red questions and blue reveal answers preserve the existing study style. The Games entry opens playable challenges directly.

Download all is explicit. Update downloaded packs excludes missing packs. Each pack supports existing verified download, retry, cancellation, install, update and removal controls. Removing material preserves preferences/bookmarks. DownloadManager jobs persist when the app is minimized; unfinished installs remain manageable from the download screen. Study content stays outside the APK.

## Clinical source policy

Original educational summaries and questions; reference links and editions are embedded in every card. Reviewed against selected WHO, CDC, EASL, AASLD/IDSA, ACG, BSG and regulator sources on 1 December 2026. This is exam revision, not a patient-specific prescribing protocol or an exhaustive hepatology textbook. International drug approval does not establish Pakistan availability.

Specific update safeguards include WHO 2024 HBV pregnancy prophylaxis, EASL 2025 AIH changes, US versus EU bulevirtide doses, 2025 obeticholic-acid withdrawal, ADQI/ICA 2024 HRS criteria and ACG 2026 peri-TIPS HE prevention. A dated guideline desk distinguishes source editions rather than claiming every guideline is newly published.

## Verification

`python scripts/test-hepatology-content.py` checks reproducibility, inventory, answer keys, games, section coverage and source dates. `HepatologyPackTest` runs every pack through the real installer validator and rejects ambiguous keys, malformed games, missing sources, duplicate choices and unknown kinds. Existing native structural tests preserve original respiratory questions and download/privacy safeguards. CI builds/tests the Android app and checks that study material is absent from the APK.

## Authoring

Edit the original TSV question banks and `scripts/hepatology/build.py`, then regenerate with `python scripts/hepatology/build.py`. Update the relevant pack revision for subsequent content changes. Run packaging to refresh the bundled catalog. Do not commit recovered legacy X-ray inputs or generated ZIPs.

## Device acceptance

Install the signed app update, open Exam → Hepatology, explicitly download a subject, open Treatment/Pregnancy, play a recall game and answer an MCQ. Confirm back returns to the subject hub, resume restores the same item, incorrect/unanswered filters change after submission, and offline mode works. Verify download minimization/resumption and that removing a pack preserves bookmarks. These checks require the signed release/device; automated build success is not a substitute for an on-device visual review.
