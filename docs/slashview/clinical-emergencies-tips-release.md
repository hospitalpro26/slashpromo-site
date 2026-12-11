# Clinical Emergencies & Poisoning — TOACS at Your Tips

Build 146 (0.44.0) adds the supplied 12 stations as a separate manual download in TOACS at Your Tips. Each station has the source scenario and three revealable questions: diagnosis, investigations and management. The existing previous/next station controls, resume state, approval checks and offline reader are reused.

The source is `TOACS-Clinical-Emergencies-Stations-1-12.pdf`, SHA-256 `c7262002a3088c13fd66e7113f6571f210ce6e0d0612a671f3fb3f8e3c91021b`. Its 14 original pages remain unchanged. Station 4 uses pages 4–5, station 5 uses pages 6–7, and each other station has one page. `scripts/build-tips-emergencies.py` splits the originals and compares every rendered page with the source. Original pages contain answers and are never used as scenario images.

The reviewed text preserves the tables, continuation pages, antidote regimens, nomogram limitations and source cautions. Additional clinical guidance is clearly labelled separately and carries primary references. Printed originals remain the reference for source layout and wording.

Access requires the existing registered account, Exam Preparation approval and TOACS at Your Tips approval. Existing approvals and downloads continue to use their current storage and account rules. The new category is `tipsemergencies`, with 12 stations and 36 core questions. Its ZIP includes the text and all station originals; the application APK contains no study assets.

Validation includes source-page pixel comparisons, independent transcription review, package manifest/hash checks, Android structural checks, and the automated Android unit/build/emulator workflows. The new navigation tests cover all 12 stations, hidden answers, all 14 original pages, offline access and blocked unapproved access. Release success must be confirmed from the signed workflow and published APK/update manifest.
