# Complete respiratory Section B and in-place material updates

Release: Slashview 0.12.30 (61), respiratory pack revision 13.

Section B now opens a Respiratory System subcategory containing all 15 cases. The stable pack key remains `clinicalrespsectionb`, and existing station IDs, bookmarks and user files are preserved. Stations 1–3 retain their existing question/answer content. Stations 4–15 contain the actual source cases, replacing the previously removed generic placeholders. The 12 added cases contain 234 original exam questions; only history prose receives small grammar edits. Comparison tables are formatted as labelled pairs for phone screens. Individual answers can be revealed and hidden without duplicating subsequent prompts.

Source: user-provided *Long Cases in Clinical Medicine*, ABM Abdullah, first edition, respiratory chapter. The original question wording and order are recorded in `scripts/fixtures/respiratory-original-questions.json`. The final respiratory case ends on PDF page 173; page 174 starts the cardiovascular chapter and is excluded.

| Case | Topic | PDF pages | Original questions added |
| --- | --- | --- | --- |
| 4 | Chronic bronchitis with emphysema | 100–104 | 19 |
| 5 | Chronic bronchitis with cor pulmonale | 105–109 | 14 |
| 6 | Bronchiectasis | 110–114 | 20 |
| 7 | Pleural effusion (tubercular) | 115–124 | 43 |
| 8 | Lung abscess | 125–129 | 16 |
| 9 | Bronchial carcinoma | 130–138 | 22 |
| 10 | Consolidation | 139–147 | 28 |
| 11 | Pneumothorax | 148–154 | 26 |
| 12 | Collapse of the lung | 155–158 | 10 |
| 13 | Superior vena cava obstruction | 159–162 | 9 |
| 14 | Diffuse parenchymal lung disease | 163–169 | 21 |
| 15 | Cystic fibrosis | 170–173 | 6 |

Historical therapeutic answers are labelled, with separate clinical clarifications where needed. The emphysema page visibly prints inhaler doses in mg; an explicit warning precedes those original values. IPF prednisolone/azathioprine treatment is specifically flagged as superseded and harmful. Original questions are never replaced by these clarifications. Clinical review remains pending; this release is a study transcription, not a prescribing protocol.

Clinical clarification references checked 30 November 2026:

- https://www.nice.org.uk/guidance/cg163/chapter/recommendations
- https://www.nice.org.uk/guidance/ng115/chapter/Recommendations
- https://www.brit-thoracic.org.uk/document-library/guidelines/pleural-disease/pleural-disease-full-supplement/
- https://doi.org/10.1136/THORAXJNL-2018-212463
- https://www.nice.org.uk/guidance/ng117/chapter/recommendations
- https://www.nice.org.uk/guidance/ng122/chapter/Management
- https://www.cff.org/medical-professionals/cftr-modulator-therapy-care-guidelines

## Material updates

The installed-pack early return previously hid all transfer/update actions. Category entry now checks the verified published catalog, compares its content hashes and revision with the installed manifest, and offers Download material update / Install material update. The respiratory subcategory checks too and displays available station counts. Checks fetch metadata only; downloading still requires a tap. Offline and failed checks preserve access to installed material. Completed transfers retain their pinned metadata and can be resumed after navigating away. Old material is kept until archive verification and atomic installation succeed. Both update availability and installation reject older revisions. Category and reader caches refresh after installation; no removal is required.

The existing bulk TOACS screen remains scoped to TOACS; long-case updates are available directly in their sections. Catalog checks are session cached for two minutes with an explicit refresh button.

Validation: exact source-question sequence and full chapter boundary checks, Android structural checks, and JVM tests covering new stations, same-revision content correction, stale catalog rejection, successful replacement, corrupt-download rollback and stale completed downloads. PR debug and signed release workflows run the JVM tests before APK assembly.
