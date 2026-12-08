# Davidson Cardiology

Version 0.38.0 (140) adds organized reading for Davidson's Principles and Practice of Medicine, 24th edition, Chapter 16. The chapter contents is printed page 385; the chapter body runs from pages 386 through 478.

## Reading

Open Davidson → Cardiology, choose a main topic, then a condition or subtopic. Text form prepares the exact source text from the account's approved local Davidson PDF. Tables and figures keep their original layout, with links to the original pages. The chapter index, page navigation, zoom, search, A–Z links and remembered topic all use the installed book's chapter-specific page mapping. Cardiology uses a different physical-page offset from Endocrinology; no fixed shared offset is assumed.

The catalog contains 127 topics and 440 reading sections across the 13 main groups shown in the chapter contents, including presenting problems, arrhythmias, coronary disease, arterial and aortic disease, valve disease, congenital disease, myocardium and pericardium. The generated metadata contains headings, relationships and source coordinates, not chapter prose or images.

## Download status

Cardiology has a visible status on its chapter, group and topic screens and in Downloads & offline. It distinguishes Not downloaded, Waiting to download, Downloading with the actual percentage and received/total megabytes, Verifying download, Saving for offline reading, Download paused and Download interrupted. Downloaded · 100% appears only when the installed book is present. Offline approval remains a separate requirement.

Cardiology is included in the existing Davidson download. Users with that verified book already installed see Downloaded · 100% without another archive or copy. The transfer percentage describes the shared Davidson download; it does not pretend that Cardiology has a separate transfer. Catalog navigation is available before download, but text and original pages require the local book.

Opening a text section displays separate local preparation progress. Text appears before illustrations finish, and the prepared text is privately cached for reopening. Leaving a section cancels obsolete work. Retry and View original page remain available on a timeout or failure. No internet is needed to prepare text from a valid downloaded book.

## Source and privacy

`scripts/build-davidson-cardiology.py` checks the exact owner-provided edition hash and generates the chapter layout metadata. It associates floating boxes and figures with their references. Font-specific substitutions preserve source ligatures where identical private-use character codes mean different characters in different source fonts. Cardiology retains the PDF's source text order. Twenty exact passages containing verified subscript or superscript notation use original-layout crops so terms, isotope numbers and unit powers remain faithful to the source; the rest remains selectable text. The installed book's search index still covers these passages. One verified graphic-label font is excluded from body-text extraction because the original PDF places its legend over an adjacent paragraph; the complete label remains visible in the original-page illustration.

The existing account, device and session approval checks remain in force. Cardiology and Endocrinology use separate chapter identities for page mapping, matching, recent topics and cached text. Original files, notes, bookmarks and existing downloads are reused. This chapter adds no source PDF, search database, extracted prose or cropped source illustrations to the public repository or APK.

## Verification

Release checks cover full source layout coverage, original figure/table crops, production text extraction and glyph normalization, chapter isolation for repeated headings, nested navigation, search, restored history, offline approval, download reuse and live progress states. Synthetic source fixtures exercise the same reader on Android without publishing private book content. Publication also requires the repository checks, Android device tests and signed APK/update-feed verification.

The independent source audit accounts for all 9,978 source text lines, including 5,061 body-font lines, with no omitted lines or duplicated text regions. All 101 figures and 110 boxes were reviewed, together with the pressure-gradient equation and two clinical examination guides. Figure 16.62 is shown as its complete original page because its legend extends into the adjoining source column. All 98 exact source-font maps were checked against the PDF font dictionaries. Private source material and audit outputs remain outside the repository.
