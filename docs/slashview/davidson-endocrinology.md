# Davidson Endocrinology

Version 0.37.0 (138) adds organized reading for Chapter 20 of Davidson’s Principles and Practice of Medicine, 24th edition. The chapter contents page is 647; the source content runs from printed pages 648 to 701.

The catalog contains nine main sections, 65 topics and 234 reading sections. It includes all 62 numbered boxes, 32 numbered figures, and both clinical-examination guide pages.

## Reading and navigation

- Open Davidson → Endocrinology, or select Endocrinology from its existing system collection.
- Choose a main topic, such as The thyroid gland, then a subtopic such as Thyrotoxicosis.
- Text form reads the corresponding source sections from the approved local PDF. Original pages opens the same topic’s printed pages with existing zoom and column controls.
- Figures and tables retain their original layout. Only one text section is expanded at a time, and its rendered images are recycled when it closes or the reader leaves the screen.
- A–Z and book search results open the organized topic where the chapter, page and heading identify it unambiguously. Page-text search remains available across the downloaded book.
- Topic filtering, navigation and reading work offline. The last Endocrinology topic is remembered separately for each approved account.

## Downloads and privacy

Version 0.37.1 (139) separates download completion from local text preparation. An installed book shows **Downloaded · 100%**. Opening a section shows preparation progress; its exact text appears before any referenced illustrations finish rendering. Prepared text is cached beside the account's private book for subsequent offline reads. The cache is bound to the complete section coordinates, catalog, source PDF and page mapping, so repeated headings such as Overview cannot share another topic's content.

Text preparation uses a cancellable worker independent of searches and approval checks, with bounded PDF scratch memory. Leaving a section cancels its pending work. A stalled section offers Retry and View original page after 60 seconds; any text already displayed remains readable if an illustration fails. Cached content remains subject to the existing book approval checks.

This update reuses the existing verified Davidson download, including its original PDF and search index. There is no second Endocrinology archive and no change to the private book’s hashes. Users who have already downloaded Davidson do not need to download it again. Other users choose Downloads & offline and download Davidson once.

The APK and public repository contain navigation/layout metadata and extraction code, not the book PDF, chapter text, figures, or tables. Content is read only from the account’s approved local book. Existing account/device/session binding, owner approval, revocation and 30-day offline renewal remain unchanged.

## Source preparation

`scripts/build-davidson-endocrinology.py` generates the chapter catalog and source coordinates from the owner-provided PDF. It validates the exact edition hash. The source PDF’s table of contents and printed chapter index are checked against actual heading locations; floating boxes and figures are associated with their references rather than whichever condition happens to share their page.

The generated resource records headings, relationships, printed-page references and source rectangles. It does not supply newly written medical advice. Edition-specific glyph substitutions are checked against the source; unverified symbols fail to the original-page option instead of being silently removed.

## Verification

Validation covers catalog/source coverage, source-coordinate extraction, synthetic source text and original-image rendering, chapter-scoped topic matching, offline navigation, search, back/recreation, download reuse, and the existing approval and pancreatitis regressions. The signed release must also pass the private-study exclusion and APK/update-feed checks.

The source audit accounts for all 460 body blocks without missing or partially covered paragraphs. All public headings were checked against the source index; no body prose enters the catalog. All 94 numbered visual crops and both examination guides passed visual review. The production PDFBox reader and glyph normalizer successfully extracted all 686 text regions from the owner's unchanged PDF, with no empty regions or unknown symbols. Source files and private audit outputs remain outside the public repository.

For 0.37.1, automated regression coverage includes early text delivery, exact cached reopening, source/coordinate invalidation, repeated-heading isolation, cancelling an obsolete section, retry/timeout behavior, live transfer states, and removal of generated cache/database temporary files during book replacement. Unrelated files are preserved. An additional private test used the unchanged 74,963,673-byte source PDF: Thyrotoxicosis Overview delivered identical text before illustration rendering in 2,503 ms cold and 3 ms cached on the test host. These are host measurements, not promised phone timings. Android tests additionally check cached text and original-image equality and capture synthetic ready/download screens.
