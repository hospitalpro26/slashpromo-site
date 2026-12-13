# Slashview Medical Dictionary

These nine optional gzip files contain read-only SQLite reference databases. Only the catalog in the Android raw resources ships inside the app. The app retrieves files from the GitHub release tag pinned in MedicalDictionary.java, checks the decoded size and SHA-256 from the signed catalog, checks both tables and installs each category atomically. Completed categories work independently. The local list of bookmarks and recent terms is device-specific. Search stays local by default. Missing-term suggestions are a separate opt-in for the current sign-in on this device. A submitted unfiltered search across the eight original packs and any installed supplement can queue a short term only when there is no match. Typing, partial downloads, filtered lists, bookmarks, recent terms and successful searches are excluded. Members have 15 seconds to undo a suggestion. Switching off or signing out discards pending reports. Offline suggestions expire after seven days. The service authenticates requests and aggregates terms without sender identifiers. The owner can change the editorial status. This never creates an entry automatically.

## Internal Medicine

The optional ninth pack contains 500 profiles in 13 specialties. It is pinned to android-163. All eight original files remain on android-158 with identical filenames, digests, bookmarks and term identifiers. The supplement can be installed alone. Selecting Internal Medicine restricts search to these profiles. A specialty filter can narrow it further. Search uses the names, abbreviations and clinical synopses, including combinations of symptom words. Matches are examples for study. The index does not assign probabilities or diagnose illness.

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
