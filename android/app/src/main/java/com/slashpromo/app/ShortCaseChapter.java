package com.slashpromo.app;

import android.net.Uri;

/** Only these private chapters can be requested or navigated inside the reader. */
enum ShortCaseChapter {
    CARDIOVASCULAR("cardiovascular", "Cardiovascular System"),
    RESPIRATORY("respiratory", "Respiratory System"),
    ABDOMEN("abdomen", "Abdomen"),
    HAEMATOLOGY("haematology", "Haematology"),
    ENDOCRINOLOGY("endocrinology", "Endocrinology"),
    NEPHROLOGY("nephrology", "Nephrology"),
    NEUROLOGY("neurology", "Neurology"),
    RHEUMATOLOGY("rheumatology", "Rheumatology");

    final String id;
    final String title;
    final String page;

    ShortCaseChapter(String id, String title) {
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
