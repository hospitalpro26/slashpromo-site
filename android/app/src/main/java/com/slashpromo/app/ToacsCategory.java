package com.slashpromo.app;

/** Metadata only: no station content, network requests or automatic downloads. */
enum ToacsCategory {
    ECG("ecg", "ECG", 30),
    XRAY("xray", "X-ray", 30),
    GASTRO("gastroenterology", "Gastroenterology", 13),
    ENDO("endocrinology", "Endocrinology", 9),
    RHEUM("rheumatology", "Rheumatology", 10),
    HEME("hematology", "Hematology", 7),
    NEURO("neurology", "Neurology", 9),
    NEPHRO("nephrology", "Nephrology", 6),
    TOX("toxicology", "Toxicology", 13),
    INFECTIOUS("infectious", "Infectious Diseases", 6),
    MISC("miscellaneous", "Miscellaneous", 5),
    MIXED("mixed", "Mixed Medicine", 10);

    final String id;
    final String title;
    final int bundledStationCount;

    ToacsCategory(String id, String title, int bundledStationCount) {
        this.id = id;
        this.title = title;
        this.bundledStationCount = bundledStationCount;
    }

    String stationFileName() {
        return this == MIXED ? "toacs.json" : "toacs-" + id + ".json";
    }

    static ToacsCategory fromId(String id) {
        for (ToacsCategory category : values()) {
            if (category.id.equals(id)) return category;
        }
        throw new IllegalArgumentException("Unknown TOACS category");
    }
}
