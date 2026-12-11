# Slashview 147 — TOACS Drugs & Dosages expansion

Status: owner approved GitHub upload and publication on 12 December 2026. Signed release verification is pending.

## Result

Expanded from 19 to 243 adult condition entries and from 20 to 134 medicines. The catalog contains 295 indication-specific regimens and 319 source links. 166 conditions include numeric medication regimens; 77 primarily need supportive, procedural, or individualized specialist management. These have explicit plans instead of an inappropriate universal prescription.

All 310 disease stations in 28 deployed clinical packs map to condition entries, including written specialties, TOACS at Your Tips, ECG, CT/MRI, skeletal/chest X-rays and cardiology/respiratory long cases. The one normal chest radiograph is excluded. There are 965 additional hepatology/TB topic mappings. Instrument-identification stations, standalone diagnostic-criteria games and duplicate MCQ exercises are not represented as new drug indications. Paediatric dosing is outside the adult reference.

## Behaviour

System browsing, Conditions A–Z, Drugs A–Z, generic/condition search and saved references work from bundled resources without downloading a study pack. Existing saved IDs and the original 19 entries remain available. No account approval, password, exam pack, user data, backend, update feed or source-book content is changed.

Entries distinguish route, formulation, frequency, duration/review, limits, monitoring, contraindications, interactions, pregnancy and organ impairment. Hydroxocobalamin gram-dose cyanide antidote and milligram-dose vitamin B12 are distinct records. Combination or alternative options are labelled by role; listed drugs are not automatically prescribed together.

The reference is broad topic coverage, not an exhaustive formulary or complete chemotherapy, resistant-TB, transplant or other individualized protocol. Regional/product differences remain explicit. Sources were consulted during preparation on 12 December 2026; this is not independent clinician sign-off.

## Reproduction and coverage

- `python scripts/merge-drugs-expansion.py` rebuilds from the pinned Build 146 baseline plus original source-attributed fragments.
- `python scripts/test-drugs-reference.py` validates schema and all condition/medicine/source links.
- `python scripts/test-drugs-toacs-coverage.py` checks deployed station coverage and prevents B12/antidote conflation.
- The chest X-ray source is reconstructed using the existing `extract-released-xray-pack.py` workflow before running coverage verification.
- Android tests exercise the bundled catalog, bidirectional search, favorites, state restoration, readable layout and treatment-plan rendering.

Publication uses the existing signed release process and production signing key. A debug build is a test artifact, not an installable update to the signed production app.

## Validation result

The Android debug build and 307 local Android unit/Robolectric tests passed, with zero failures, errors or skipped tests. Catalog integrity, all 310 required disease-station mappings, native structural/privacy checks and the study-content-free APK check passed. Focused source checks covered high-risk antidotes, thrombolysis, insulin/electrolytes and indication-specific anticoagulants. No physical-device, signed-release or independent clinician approval is claimed.
