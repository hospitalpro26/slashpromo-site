package com.slashpromo.app;

/** Metadata only: no station content, network requests or automatic downloads. */
enum ToacsCategory {
    ECG("ecg", "ECG", 30),
    INSTRUMENTS("instruments", "Instruments", 15),
    BRAINCT("brainct", "CT Brain", 12),
    CHESTCT("chestct", "Chest CT", 8),
    HEPATOBILIARYCT("hepatobiliaryct", "Hepatobiliary & Pancreatic CT", 7),
    RENALCT("renalct", "Renal CT", 6),
    SPINEMRI("spinemri", "Spine MRI", 10),
    BRAINMRI("brainmri", "Brain MRI", 10),
    XRAY("xray", "General X-rays", 30),
    SKULL("skull", "Skull X-rays", 10),
    SPINE("spine", "Spine & Hip X-rays", 10),
    HANDS("hands", "Hand X-rays", 10),
    GASTRO("gastroenterology", "Gastroenterology", 13),
    ENDO("endocrinology", "Endocrinology", 9),
    RHEUM("rheumatology", "Rheumatology", 10),
    HEME("hematology", "Hematology", 7),
    NEURO("neurology", "Neurology", 9),
    TIPS_NEUROLOGY("tipsneurology", "TOACS at Your Tips · Neurology", 9),
    TIPS_INFECTIOUS("tipsinfectious", "TOACS at Your Tips · Infectious Diseases", 6),
    TIPS_NEPHROLOGY("tipsnephrology", "TOACS at Your Tips · Nephrology", 6),
    TIPS_EMERGENCIES("tipsemergencies", "TOACS at Your Tips · Clinical Emergencies & Poisoning", 12),
    TIPS_MISCELLANEOUS("tipsmiscellaneous", "TOACS at Your Tips · Miscellaneous", 5),
    TIPS_ECG("tipsecg", "TOACS at Your Tips · ECG", 29),
    TIPS_INSTRUMENTS("tipsinstruments", "TOACS at Your Tips · Instruments", 12),
    TIPS_SCAN("tipsscan", "TOACS at Your Tips · CT Scan", 13),
    TIPS_CHEST("tipschest", "TOACS at Your Tips · Chest X-rays", 10),
    TIPS_SPINE("tipsspine", "TOACS at Your Tips · Spine X-rays", 2),
    TIPS_HAND("tipshand", "TOACS at Your Tips · Hand X-rays", 4),
    TIPS_SKULL("tipsskull", "TOACS at Your Tips · Skull X-rays", 5),
    TIPS_FUNDOSCOPY("tipsfundoscopy", "TOACS at Your Tips · Fundoscopy", 4),
    TIPS_GASTRO("tipsgastroenterology", "TOACS at Your Tips · Gastroenterology", 13),
    TIPS_RHEUM("tipsrheumatology", "TOACS at Your Tips · Rheumatology", 10),
    TIPS_ENDO("tipsendocrinology", "TOACS at Your Tips · Endocrinology", 11),
    TIPS_HEME("tipshematology", "TOACS at Your Tips · Hematology", 7),
    NEPHRO("nephrology", "Nephrology", 6),
    TOX("toxicology", "Toxicology", 13),
    INFECTIOUS("infectious", "Infectious Diseases", 6),
    MISC("miscellaneous", "Miscellaneous", 5),
    CLINICAL_CARDIO("clinicalcardio", "Cardiology", 17),
    CLINICAL_RESP("clinicalresp", "Respiratory Medicine", 15),
    CLINICAL_RESP_SECTION_B("clinicalrespsectionb", "Respiratory System", 15),
    MIXED("mixed", "Mixed Medicine", 10),
    TB_MCQS("tbmcqs", "TB · MCQs", 100),
    TB_TOPICS("tbtopics", "TB · Topics", 50),
    TB_EXTRA("tbextra", "TB · Extrapulmonary TB", 16),
    TB_GUIDES("tbguides", "TB · Latest Guidelines", 5),
    TB_RADIOLOGY("tbradiology", "TB · Radiology", 7),
    HEPA("hepa", "Hepatitis A", 32),
    HEPB("hepb", "Hepatitis B", 57),
    HEPC("hepc", "Hepatitis C", 57),
    HEPD("hepd", "Hepatitis D", 57),
    HEPE("hepe", "Hepatitis E", 57),
    HEPHCC("hephcc", "Hepatocellular carcinoma", 32),
    HEPTRANSPLANT("heptransplant", "Liver transplantation", 32),
    HEPBIOPSY("hepbiopsy", "Liver biopsy", 32),
    HEPTIPS("heptips", "TIPS", 32),
    HEPASCITES("hepascites", "Ascites & hydrothorax", 32),
    HEPVARICES("hepvarices", "Varices & portal hypertension", 32),
    HEPENCEPH("hepenceph", "Hepatic encephalopathy", 32),
    HEPAIH("hepaih", "Autoimmune hepatitis", 32),
    HEPPBC("heppbc", "Primary biliary cholangitis", 32),
    HEPPSC("heppsc", "Primary sclerosing cholangitis", 32),
    HEPMASLD("hepmasld", "MASLD & MASH", 32),
    HEPALD("hepald", "Alcohol-associated liver disease", 32),
    HEPWILSON("hepwilson", "Wilson disease", 32),
    HEPIRON("hepiron", "Haemochromatosis", 32),
    HEPDILI("hepdili", "Drug-induced liver injury", 32),
    HEPALF("hepalf", "Acute liver failure", 32),
    HEPHRS("hephrs", "Hepatorenal syndrome & AKI", 32),
    HEPSBP("hepsbp", "Spontaneous bacterial peritonitis", 32),
    HEPCIRRHOSIS("hepcirrhosis", "Cirrhosis & integrated care", 32),
    HEPVASCULAR("hepvascular", "Budd–Chiari & vascular liver disease", 32),
    HEPMIXED("hepmixed", "Mixed hepatology exam", 100),
    CRITERIA("criteria", "Diagnostic Criteria", 71);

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

    boolean isHepatology() { return name().startsWith("HEP") && this != HEPATOBILIARYCT; }

    boolean isTuberculosis() { return id.startsWith("tb"); }

    // Earlier Instrument editions used a different question order and source photographs.
    static final int INSTRUMENTS_BOOK_REVISION = 4;
    static final int IMAGING_BOOK_REVISION = 5;

    boolean isImagingBook() {
        return this == TIPS_SCAN || this == TIPS_CHEST || this == TIPS_SPINE
                || this == TIPS_HAND || this == TIPS_SKULL;
    }

    boolean modifiedStudyBook() {
        return this == TIPS_GASTRO || this == TIPS_RHEUM || this == TIPS_ENDO || this == TIPS_HEME;
    }

    boolean hasBookDiagram() {
        return this == TIPS_INSTRUMENTS || isImagingBook();
    }

    boolean acceptsRevision(long version) {
        if (isImagingBook()) return version == IMAGING_BOOK_REVISION;
        if (this == TIPS_FUNDOSCOPY) return version >= 2;
        return this != TIPS_INSTRUMENTS || version >= INSTRUMENTS_BOOK_REVISION;
    }

    boolean isTips() { return name().startsWith("TIPS_"); }

    /** Shared by navigation, background transfers and offline content access. */
    String examSection() {
        if (isTips()) return "toacs-tips";
        if (isTuberculosis()) return "tuberculosis";
        if (isHepatology()) return "hepatology";
        if (this == CRITERIA) return "diagnostic-criteria";
        return isLongCase() ? "clinical-cases" : "fcps-toacs";
    }

    String tipsTitle() { return title.replace("TOACS at Your Tips · ", ""); }

    boolean acceptsScenarioImage(String path) {
        return isTips() && path != null && path.matches(id + "/[a-zA-Z0-9_-]+[.](png|jpg|webp)");
    }

    boolean acceptsOriginalPdf(String path) {
        return isTips() && path != null
                && path.matches(id + "/[a-zA-Z0-9_-]+[.]pdf");
    }

    boolean isLongCase() {
        return this == CLINICAL_CARDIO || this == CLINICAL_RESP || this == CLINICAL_RESP_SECTION_B;
    }

    boolean isRadiograph() {
        return this == XRAY || this == SKULL || this == SPINE || this == HANDS;
    }

    boolean isCt() {
        return this == BRAINCT || this == CHESTCT || this == HEPATOBILIARYCT || this == RENALCT;
    }

    boolean isMri() {
        return this == SPINEMRI || this == BRAINMRI;
    }

    String imageCreditKey() {
        if (this == INSTRUMENTS) return "instrumentCredit";
        if (this == ECG) return "ecgCredit";
        if (isCt()) return "ctCredit";
        return isMri() ? "mriCredit" : "xrayCredit";
    }

    boolean hasImages() {
        return this == TB_RADIOLOGY || this == ECG || this == INSTRUMENTS || isCt() || isMri() || isRadiograph();
    }

    String imageKey() {
        if (this == INSTRUMENTS) return "instrumentImage";
        if (this == ECG) return "ecgImage";
        if (isCt()) return "ctImage";
        return isMri() ? "mriImage" : "xrayImage";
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
