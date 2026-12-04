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
    INSTRUMENTS("instruments", "Instruments", Section.INTERPRETATIONS),
    HEPATOBILIARY("system-hepatobiliary", "Hepatobiliary", Section.SYSTEM_WISE),
    GASTROINTESTINAL("system-gastrointestinal", "Gastrointestinal", Section.SYSTEM_WISE),
    PERIPHERAL_VASCULAR("system-peripheral-vascular", "Peripheral vascular", Section.SYSTEM_WISE),
    LYMPHATIC("system-lymphatic", "Lymphatic", Section.SYSTEM_WISE),
    NEUROMUSCULAR("system-neuromuscular", "Neuromuscular", Section.SYSTEM_WISE),
    PLEURAL("system-pleural", "Pleural disease", Section.SYSTEM_WISE),
    VALVULAR("system-valvular", "Valvular heart disease", Section.SYSTEM_WISE),
    THYROID("system-thyroid", "Thyroid disorders", Section.SYSTEM_WISE),
    RENAL_URINARY("system-renal-urinary", "Renal masses and urinary findings", Section.SYSTEM_WISE),
    RETINAL("system-retinal", "Retina and optic disc", Section.SYSTEM_WISE),
    CONGENITAL_HEART("system-congenital-heart", "Congenital heart disease", Section.SYSTEM_WISE),
    RHYTHM_CONDUCTION("system-rhythm-conduction", "Cardiac rhythm and conduction", Section.SYSTEM_WISE),
    OBSTRUCTIVE_AIRWAYS("system-obstructive-airways", "Obstructive airway disease", Section.SYSTEM_WISE),
    ANAEMIA_MARROW("system-anaemia-marrow", "Anaemia and marrow disorders", Section.SYSTEM_WISE),
    PITUITARY_ADRENAL("system-pituitary-adrenal", "Pituitary and adrenal disorders", Section.SYSTEM_WISE),
    DIABETES("system-diabetes", "Diabetes and its complications", Section.SYSTEM_WISE),
    CRANIAL_NERVES("system-cranial-nerves", "Cranial nerves and eye movements", Section.SYSTEM_WISE),
    MOVEMENT_ATAXIA("system-movement-ataxia", "Movement disorders and ataxia", Section.SYSTEM_WISE),
    INFLAMMATORY_ARTHRITIS("system-inflammatory-arthritis", "Inflammatory arthritis", Section.SYSTEM_WISE),
    INFLAMMATORY_SKIN("system-inflammatory-skin", "Inflammatory and blistering skin disorders", Section.SYSTEM_WISE),
    EXAMINATION_FOUNDATIONS("system-examination-foundations", "Examination by system", Section.SYSTEM_WISE),
    MYOCARDIAL_PERICARDIAL("system-myocardial-pericardial", "Myocardial and pericardial disease", Section.SYSTEM_WISE),
    LUNG_PARENCHYMA("system-lung-parenchyma", "Parenchymal lung disease", Section.SYSTEM_WISE),
    THORACIC_IMAGING("system-thoracic-imaging", "Thoracic masses and chest radiographs", Section.SYSTEM_WISE),
    ABDOMINAL_FINDINGS("system-abdominal-findings", "Abdominal masses, ascites and jaundice", Section.SYSTEM_WISE),
    HAEMOSTASIS("system-haemostasis", "Purpura and haematology interpretation", Section.SYSTEM_WISE),
    CENTRAL_NEUROLOGY("system-central-neurology", "Spinal cord and cerebral localisation", Section.SYSTEM_WISE),
    AUTOIMMUNE_VASCULITIS("system-autoimmune-vasculitis", "Connective tissue disease and vasculitis", Section.SYSTEM_WISE),
    BONE_JOINT("system-bone-joint", "Bone and joint signs", Section.SYSTEM_WISE),
    GENETIC_ENDOCRINE("system-genetic-endocrine", "Genetic syndromes and reproductive endocrinology", Section.SYSTEM_WISE),
    SKIN_INFECTIONS("system-skin-infections", "Cutaneous and mucosal infections", Section.SYSTEM_WISE),
    SKIN_HAIR("system-skin-hair", "Skin, hair, nail changes and tumours", Section.SYSTEM_WISE),
    HEAD_NECK_SIGNS("system-head-neck-signs", "Head, neck and eye signs", Section.SYSTEM_WISE),
    ECG_INTERPRETATION("system-ecg-interpretation", "ECG interpretation and practice", Section.SYSTEM_WISE),
    CSF_IMAGING("system-csf-imaging", "CSF, CT and MRI interpretation", Section.SYSTEM_WISE),
    BEDSIDE_INSTRUMENTS("system-bedside-instruments", "Bedside instruments and emergency equipment", Section.SYSTEM_WISE);

    enum Section {
        SHORT_CASES("Section A · Short Cases"),
        INTERPRETATIONS("Section B · Common Interpretations in Medicine"),
        SYSTEM_WISE("System-wise short cases");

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
