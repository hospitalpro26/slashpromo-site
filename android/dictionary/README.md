# Slashview Medical Dictionary

These nine optional gzip files contain read-only SQLite reference databases. Only the catalog in the Android raw resources ships inside the app. The app retrieves files from the GitHub release tag pinned in MedicalDictionary.java, checks the decoded size and SHA-256 from the signed catalog, checks both tables and installs each category atomically. Completed categories work independently. The local list of bookmarks and recent terms is device-specific. Search stays local by default. Missing-term suggestions are a separate opt-in for the current sign-in on this device. A submitted unfiltered search across the eight original packs and any installed supplement can queue a short term only when there is no match. Typing, partial downloads, filtered lists, bookmarks, recent terms and successful searches are excluded. Members have 15 seconds to undo a suggestion. Switching off or signing out discards pending reports. Offline suggestions expire after seven days. The service authenticates requests and aggregates terms without sender identifiers. The owner can change the editorial status. This never creates an entry automatically.

## DRs Clinical expansion (Android 196)

The Internal Medicine download now contains 14,072 records. It adds 298 original definitions and expands the search names of 238 existing entries. Prior editions remain readable while a new download is verified. Saved entry identifiers are unchanged. The long name of the VDRL test now belongs to its own record, separate from the rapid plasma reagin test.

The supplementary file `scripts/medicine-index/drs-clinical.json` contains the terms, search names and page references from the study review. New definitions have a source link. No chapter text or images are included. The same database supports Android and the iPhone web app. Use the build and verification commands below with all prior reference archives present. The resulting manifest retains both earlier offline editions.

## Internal Medicine study edition (Android 193)

The optional Internal Medicine download includes the original 500 specialty profiles and a study vocabulary selected from the eight existing dictionary packs, alongside additional medicine and clinical entries. The single expanded database works independently. An existing 500-profile download remains readable if the user has not updated or an update fails. The updated app checks the database digest and row counts before changing editions. Saved IDs continue to work. Removing the category explicitly removes both local editions.

The offline study index covers TOACS, TOACS at Your Tips, Short Cases, Long Cases, DRs Clinical, CMDT 2026, the Oxford Handbook of Clinical Medicine, Davidson’s 24th edition, MRCP2 and Drugs & Dosages. Labels describe terminology matches in study material, including titles, captions, clinical examples and MCQ distractors. They are separate from definition credits. A match is not evidence for an indication, answer or diagnosis. Multiple sources can match a single term. OCR, ambiguous abbreviations, variant names, figures and limits of the reference vocabulary can leave gaps or false matches. The edition has not been independently clinically reviewed.

The file scripts/medicine-index/sources.tsv contains selected reference IDs and study codes, not excerpts. Codes are defined in scripts/expand-internal-medicine.py. The two JSON files contain supplemental descriptions and references. Follow the existing source attribution and reuse terms below. No member data, book pages or exam answers are part of this download. The original eight files remain pinned at android-158. The earlier Internal Medicine database remains in the repository for offline migration and reproducibility.

Run `python3 -B scripts/expand-internal-medicine.py` from the repository root with Python 3.12 and the existing reference archives. Then run `python3 -B scripts/check-internal-medicine.py`. If the build environment changes the output digest, re-check the archive and synchronize the iPhone web manifest before any release. The earlier 500-profile builder is for the baseline only. Do not use it to replace the expanded catalog.

## Baseline edition (Android 163)

The earlier optional ninth pack contained 500 profiles in 13 specialties. It is pinned to android-163. All eight original files remain on android-158 with identical filenames, digests, bookmarks and term identifiers. The supplement can be installed alone. Selecting Internal Medicine restricts search to these profiles. A specialty filter can narrow it further. Search uses the names, abbreviations and clinical synopses, including combinations of symptom words. Matches are examples for study. The index does not assign probabilities or diagnose illness.

The editorial index in `scripts/internal-medicine.txt` uses a heading per specialty followed by pipe-delimited rows. Fields are stable source ID, exact reference heading, display title, semicolon-separated aliases, Slashview presentation and optional clinical overview. M and G select MedlinePlus health topics and genetics descriptions respectively. US emergency numbers in these profiles are replaced with local emergency services. D indicates original study notes with a linked MeSH terminology record. Reference headings can describe a broader topic than the profile. Scope, age of onset, severity and absence of symptoms vary. The summaries have not undergone independent clinical peer review.

Run `python -B scripts/build-internal-medicine.py INPUT_DIRECTORY` using the same pinned desc.gz, med.zip and genetics.xml listed below. The builder validates source identity, distinct profile content and database integrity, then updates only this catalog entry. Android tests install the real compressed archive and check every title, each specialty, symptom and alias lookups, standalone offline reading, preserved originals and interrupted transfers.

## Sources and reuse

- U.S. National Library of Medicine, [MeSH 2026](https://www.nlm.nih.gov/databases/download/mesh.html), selected English headings, search terms, relations and terminology notes. See the [MeSH terms](https://www.nlm.nih.gov/databases/download/terms_and_conditions_mesh.html).
- Source: MedlinePlus, National Library of Medicine. Selected [health topic summaries](https://medlineplus.gov/xml.html), 12 December 2026, and [genetic condition descriptions](https://medlineplus.gov/about/developers/geneticsdatafilesapi/), retrieved December 2026. The [reuse policy](https://medlineplus.gov/about/using/usingcontent/) covers these public domain summaries. Licensed encyclopedia articles, drug monographs, linked content and images are excluded.
- NCI Thesaurus™ from the National Cancer Institute, Enterprise Vocabulary Services, December 2026 flat file. [Terms](https://evs.nci.nih.gov/ftp1/NCI_Thesaurus/ThesaurusTermsofUse.htm) and [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Selected definitions and search terms were regrouped, indexed, joined with other sources and cross-linked by Slashview. This is an independent compilation with no NCI or NLM endorsement.
- Selected Slashview definitions cite the reference in the entry. The dictionary supports study. Terminology notes can reflect older conventions and do not establish diagnostic or treatment protocols. Some US summaries discuss US services.

## Building a new edition

The generator takes a directory with the following source snapshots. API files may rotate. Compare the new snapshots against the previous edition and review changes before updating the source digest pins.

- [desc.gz](https://nlmpubs.nlm.nih.gov/projects/mesh/MESH_FILES/xmlmesh/desc2026.gz)
- [med.zip](https://medlineplus.gov/xml/mplus_topics_compressed_2026-12-12.zip)
- [genetics.xml](https://medlineplus.gov/download/ghr-summaries.xml)
- [nci.zip](https://evs.nci.nih.gov/ftp1/NCI_Thesaurus/Thesaurus.FLAT.zip)

Run `python scripts/build-medical-dictionary.py INPUT_DIRECTORY` with Python 3.12, set the dictionary edition to the new release tag and review changes to the catalog, tests and downloads. Existing APKs use the original tagged files. The automated Android tests install the actual archives without network access, check offline lookup and verify that interrupted downloads never become available.
