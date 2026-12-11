# Drugs & Dosages

Slashview’s home screen has a Clinical reference entry for adult conditions and
indication-specific medication regimens. Systems lead to conditions and their
treatment approach. The separate Drugs A–Z view shows a medicine’s cautions and
the same regimens grouped by condition. Universal Smart Search passes its query
to the reference. All reference text, navigation, search and saved items work
offline; opening prescribing sources uses the device’s browser.

## Content scope

This initial reference is a selected adult collection, not a complete formulary
or a complete treatment protocol for every listed condition. Its content is
originally written from the linked official US/UK product information and NICE
guidance. Each regimen identifies its indication, formulation/route, frequency,
duration or review interval, and dose limit. Relevant differences between a
guideline regimen and a product licence are stated in the entry. Local
formulations, resistance patterns, patient factors and Pakistan prescribing
protocols still determine clinical use.

The initial collection contains 10 systems, 19 conditions, 20 medicines and 25
indication-specific regimens, with 29 official source links checked on
2026-12-08. Systems include cardiovascular, endocrine/metabolic, respiratory,
infection, renal/urinary, gastroenterology, neurology, rheumatology, allergy and
dermatology.

The source-check date records when sources were consulted; it does not imply
independent clinician approval. No pediatric dose conversion, patient-data
collection, automated prescribing recommendation or dose calculator is included.

## Implementation

- `DrugsDosagesActivity` provides native screens, expandable cautions, favorites,
  source links, accessible controls and navigation state restoration.
- `DrugReferenceCatalog` validates identifiers, medication links and sources,
  then supports bidirectional condition/medicine search and aliases.
- `res/raw/drugs_dosages.json` holds source-attributed reference content. It does
  not include any private book content or patient information.
- `scripts/test-drugs-reference.py` checks completeness and referential integrity.
- Catalog and Activity unit tests exercise real bundled content and navigation.

Release numbering and public publication are separate from this prepared change.
The pending Davidson pancreatitis change is preserved in the branch base.

## Validation

The content integrity checker and existing native structural checks pass. The
local Android unit suite passes all 152 tests (zero failures/skips), including
four catalog tests and five Activity tests. These cover both navigation paths,
alias search, exact indication-linked dosing, source integrity, favorites,
recreation/back behavior and compact-width large-text layout. These are automated
checks, not a physical-device or independent clinical validation.

## Initial coverage

| System | Conditions |
|---|---|
| Cardiovascular | Hypertension; Stable heart failure with reduced ejection fraction; Dyslipidaemia |
| Endocrinology & metabolism | Type 2 diabetes mellitus; Primary hypothyroidism |
| Respiratory | Reversible bronchospasm: rescue inhaler; COPD exacerbation; Community-acquired pneumonia: low severity |
| Gastroenterology | Symptomatic gastro-oesophageal reflux; Active duodenal ulcer; Occasional constipation |
| Neurology | Migraine — acute attack |
| Rheumatology & musculoskeletal | Osteoarthritis — pain treatment; Acute gout flare |
| Allergy & ENT | Allergic rhinitis — symptom relief |
| Dermatology | Tinea corporis / pedis — localised skin infection; Localised mild dermatitis / eczema |
| Renal & urinary | Uncomplicated cystitis: nonpregnant adult women |
| Infectious diseases | Herpes zoster: immunocompetent adult |

## TOACS expansion prepared in Build 147

See [the expansion report](drugs-toacs-expansion.md) for the current scope, coverage, validation and release status. The initial counts above describe the original baseline.
