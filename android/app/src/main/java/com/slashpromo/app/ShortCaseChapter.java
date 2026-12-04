package com.slashpromo.app;

import android.net.Uri;

/** Only these private chapters can be requested or navigated inside the reader. */
enum ShortCaseChapter {
    GENERAL_EXAMINATION("general-examination", "General Examination"),
    CARDIOVASCULAR("cardiovascular", "Cardiovascular System"),
    RESPIRATORY("respiratory", "Respiratory System"),
    ABDOMEN("abdomen", "Abdomen"),
    HAEMATOLOGY("haematology", "Haematology"),
    ENDOCRINOLOGY("endocrinology", "Endocrinology"),
    NEPHROLOGY("nephrology", "Nephrology"),
    NEUROLOGY("neurology", "Neurology"),
    RHEUMATOLOGY("rheumatology", "Rheumatology"),
    EYE("eye", "Examination of the Eye"),
    DERMATOLOGY("dermatology", "Dermatology"),
    MISCELLANEOUS("miscellaneous", "Miscellaneous"),
    DATA_INTERPRETATION("data-interpretation", "Data Interpretation", Section.INTERPRETATIONS),
    IMAGING("imaging", "X-ray, CT and MRI", Section.INTERPRETATIONS),
    ECG_FOUNDATIONS("ecg-foundations", "ECG · Fundamentals and interpretation", Section.INTERPRETATIONS),
    ECG_TRACINGS("ecg-tracings", "ECG · Common tracings", Section.INTERPRETATIONS),
    PICTURES("pictures", "Pictures", Section.INTERPRETATIONS),
    INSTRUMENTS("instruments", "Instruments", Section.INTERPRETATIONS);

    enum Section {
        SHORT_CASES("Section A · Short Cases"),
        INTERPRETATIONS("Section B · Common Interpretations in Medicine");

        final String title;

        Section(String title) { this.title = title; }
    }

    final Section section;

    final String id;
    final String title;
    final String page;

    ShortCaseChapter(String id, String title) {
        this(id, title, Section.SHORT_CASES);
    }

    ShortCaseChapter(String id, String title, Section section) {
        this.section = section;
        this.id = id;
        this.title = title;
        page = "https://appassets.androidplatform.net/short-cases/" + id;
    }

    boolean contains(Uri uri) {
        return uri != null && page.equals(uri.buildUpon().fragment(null).build().toString());
    }

    static ShortCaseChapter byId(String id) {
        for (ShortCaseChapter chapter : values()) {
            if (chapter.id.equals(id)) return chapter;
        }
        return null;
    }
}
