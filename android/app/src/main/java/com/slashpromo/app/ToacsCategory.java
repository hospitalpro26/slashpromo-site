package com.slashpromo.app;

/** Metadata only: no station content, network requests or automatic downloads. */
enum ToacsCategory {
    ECG("ecg", "ECG", 30),
    BRAINCT("brainct", "CT Brain", 12),
    XRAY("xray", "General X-rays", 30),
    SKULL("skull", "Skull X-rays", 10),
    SPINE("spine", "Spine & Hip X-rays", 10),
    HANDS("hands", "Hand X-rays", 10),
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

    boolean isRadiograph() {
        return this == XRAY || this == SKULL || this == SPINE || this == HANDS;
    }

    boolean hasImages() {
        return this == ECG || this == BRAINCT || isRadiograph();
    }

    String imageKey() {
        if (this == ECG) return "ecgImage";
        return this == BRAINCT ? "ctImage" : "xrayImage";
    }

    boolean acceptsImage(String path) {
        return hasImages() && path != null && path.matches(id + "/[a-zA-Z0-9_-]+[.](png|jpg|webp)");
    }

    static ToacsCategory fromId(String id) {
        for (ToacsCategory category : values()) {
            if (category.id.equals(id)) return category;
        }
        throw new IllegalArgumentException("Unknown TOACS category");
    }
}
