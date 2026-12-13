# Slashview English Dictionary, Android 161

These optional offline SQLite packs are distributed separately from the APK. The pinned catalog in the signed app is `android/app/src/main/res/raw/english_dictionary.json`. It records the byte count, expanded size, entry count, compressed filename and SHA-256 of each expanded database. Each download is checked before installation. The first two packs contain 5,534 high-frequency and practice words. The remaining 26 packs are alphabetical. Range labels are abbreviated.

## Attribution and reuse

* Dictionary content © [English Wiktionary contributors](https://en.wiktionary.org/wiki/Wiktionary:Copyrights), extracted by Tatu Ylönen using [Wiktextract](https://github.com/tatuylonen/wiktextract) via [Kaikki.org](https://kaikki.org/). The adapted dictionary is released under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). The app links to the original entry and its history for each headword at `https://en.wiktionary.org/wiki/{title}#English` and for Urdu reverse glosses at `https://en.wiktionary.org/wiki/{title}#Urdu`. See the History tab on each page for contributors. Source entries were selected, cleaned, truncated, combined by normalised spelling and indexed. Quotation records were excluded. Alternate forms are searchable separately. Direct translations come from the English entries. Related Urdu terms are derived from part-of-speech matched reverse glosses and require sense checking.
* Separate sentence examples in the sample field © the individual [Tatoeba](https://tatoeba.org/) contributors, [CC BY 2.0 France](https://creativecommons.org/licenses/by/2.0/fr/). Each unchanged sentence is stored with the contributor name and original sentence ID, displayed as a source link of the form `https://tatoeba.org/en/sentences/show/{id}`. Paired Urdu examples are linked translations by the separately credited contributors. [Source exports](https://downloads.tatoeba.org/exports/per_language/).
* The in-app practice lessons and everyday uses are original. Optional machine translations use Google Translate via ML Kit and are generated on the device. They are separate from the downloadable dictionary. Google branding in the attribution is from [Google](https://www.gstatic.com/images/branding/googlelogo/2x/googlelogo_color_42x16dp.png) and belongs to Google.

## Rebuilding

Use Python 3.12 with orjson and SQLite. The builder verifies input hashes. Upstream dumps change over time. Review new data and update pins for a new edition. Keep input files outside the repository.

| Local file | Source |
| --- | --- |
| English.gz | [Kaikki English](https://kaikki.org/dictionary/English/kaikki.org-dictionary-English.jsonl.gz) |
| Urdu.gz | [Kaikki Urdu](https://kaikki.org/dictionary/Urdu/kaikki.org-dictionary-Urdu.jsonl.gz) |
| eng_sentences_detailed.bz2 | [Tatoeba English](https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences_detailed.tsv.bz2) |
| urd_sentences_detailed.bz2 | [Tatoeba Urdu](https://downloads.tatoeba.org/exports/per_language/urd/urd_sentences_detailed.tsv.bz2) |
| eng-urd_links.bz2 | [Tatoeba links](https://downloads.tatoeba.org/exports/per_language/eng/eng-urd_links.tsv.bz2) |

```sh
python scripts/build-english-lexicon.py ../lex prepare
python scripts/build-english-lexicon.py ../lex
```

## Coverage of this snapshot

608,095 distinct normalised headwords and expressions have a definition. They include 141,026 multiword entries. The 694,764 form-to-entry links are excluded from this count. There are 848,868 recorded senses, 59,791 entries with at least one example and 8,848 with a direct Urdu equivalent or reverse gloss. Examples include 1,758 entries with a linked English and Urdu sentence pair. These figures exclude the separate original practice material and machine translations. General dictionary entries can include technical, historical, offensive or adult vocabulary. Games and daily prompts use the limited original study deck.
