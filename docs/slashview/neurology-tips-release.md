# TOACS at Your Tips: complete Neurology

Slashview 0.40.0 (Build 142) expands the independently downloadable Neurology system from one to nine stations. The existing first-station identity and questions remain stable, so saved question progress continues to resolve.

## Source fidelity

The user-supplied `Neurology_TOACS (1).pdf` has 18 pages; SHA-256 is `66245f91d14e08e5077aed1b1830e527ff9ff39dec70f7bf7385db9940b5a50e`. All original pages are retained. Every extracted page was compared with its source using rendered pixel equality. The source's station index is appended to the last original PDF and can be opened directly from the system menu. Reusing that file keeps the pack compatible with Build 141's required-file validation.

| Station | Original pages | Topic |
| --- | --- | --- |
| 1 | 1-2 | Idiopathic intracranial hypertension |
| 2 | 3 | Miller Fisher syndrome |
| 3 | 4-5 | Multiple sclerosis |
| 4 | 6-7 | Hypokalaemic periodic paralysis and GBS differential |
| 5 | 8-9 | Lateral medullary syndrome |
| 6 | 10-11 | Myasthenia gravis |
| 7 | 12-13 | Dorsal myelopathy |
| 8 | 14-15 | B12-related subacute combined degeneration |
| 9 | 16-17, with index on 18 | Bacterial meningitis, both original layouts |

There are 27 original questions. Text from source tables, captions and supplemental notes is retained with the source answers or under "More from the original PDF". The repeated GBS treatment bullets at the top of page 8 belong to the preceding station and are identified as such. Station 9 combines unique details from the two original layouts without duplicating the questions; both original pages remain available.

## Added teaching

Nine dated, referenced clinical updates, 27 exam tips and nine memory aids are separate from the original PDF answers. Treatment corrections are displayed immediately after the relevant management answer. Additional learning notes and original supplemental notes are available after answer reveal. Topic names in the original index are explicitly signposted to avoid accidental answer spoilers.

Corrections address, among other issues, pregnancy and modafinil in MS, differentiating potassium replacement from GBS treatment, individualised dissection antithrombotics, selecting MG thymectomy candidates, cause-specific myelopathy and B12 treatment, and the source's incorrect dexamethasone duration in meningitis. Source URLs and review date are included in the downloaded JSON and available offline as text.

## Download and data preservation

Only `tipsneurology` changes, from revision 16 to 17. All other 57 catalog entries and archive hashes are unchanged. The source material stays in a manually downloaded study pack and is excluded from the APK. Existing account gates, private libraries, notes and downloads are retained. The new APK is required to see the new learning-note controls; the pack's original answers and pages remain readable by Build 141.

## Validation

Local checks cover all 18 original pages, complete station/question counts, increasing download revision, compatibility with the older required-file manifest, unchanged other packs, native project structure and ECG integrity. Automated Android tests cover hidden/revealed learning notes, legacy one-station packs, upgrade to nine stations, original PDF/index integrity, saved question restoration and original-index opening/zoom/navigation. GitHub unit, build and device checks must pass before merging; the signed release workflow then verifies the signing identity, study-free APK and uploaded pack checksums before publication.
