package com.slashpromo.app;

import android.content.Context;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The member permissions stored inside a single account- and session-bound exam ticket. */
final class ExamPolicy {
    static final List<String> SECTIONS = Collections.unmodifiableList(Arrays.asList(
            "fcps-toacs", "clinical-cases", "diagnostic-criteria", "tuberculosis",
            "hepatology", "short-cases", "long-cases", "oxford-clinical",
            "cmdt-2026", "davidson-24", "toacs-tips", "tips-mcqs"));

    final int revision;
    final boolean copyMcq, whatsappMcq;
    final boolean treatmentKnown, treatmentEnabled, neurology, cardiology, gastroKnown, gastroenterology,
            pulmonaryKnown, pulmonary, poisoningKnown, poisoning, originalPdf;
    private final Set<String> blocked = new HashSet<>();

    ExamPolicy(JSONObject policy) throws JSONException {
        Object version = policy.get("revision");
        revision = policy.getInt("revision");
        if (!(version instanceof Number) || revision < 0 || ((Number) version).doubleValue() != revision)
            throw new JSONException("Invalid permission revision");
        JSONArray denied = policy.getJSONArray("blocked");
        for (int i = 0; i < denied.length(); i++) {
            String section = denied.getString(i);
            if (!SECTIONS.contains(section)) throw new JSONException("Unknown exam section");
            blocked.add(section);
        }
        // A missing flag or a string such as "true" never enables an export.
        copyMcq = Boolean.TRUE.equals(policy.opt("copyMcq"));
        whatsappMcq = Boolean.TRUE.equals(policy.opt("whatsappMcq"));
        // Older tickets remain valid for their existing sections, never for new permissions.
        JSONObject t = policy.optJSONObject("treatment");
        treatmentKnown = t != null && t.opt("enabled") instanceof Boolean
                && t.opt("neurology") instanceof Boolean && t.opt("cardiology") instanceof Boolean
                && t.opt("originalPdf") instanceof Boolean;
        treatmentEnabled = treatmentKnown && t.optBoolean("enabled");
        neurology = treatmentKnown && t.optBoolean("neurology");
        cardiology = treatmentKnown && t.optBoolean("cardiology");
        gastroKnown = treatmentKnown && t.opt("gastroenterology") instanceof Boolean;
        gastroenterology = gastroKnown && t.optBoolean("gastroenterology");
        pulmonaryKnown = treatmentKnown && t.opt("pulmonary") instanceof Boolean;
        pulmonary = pulmonaryKnown && t.optBoolean("pulmonary");
        poisoningKnown = gastroKnown && pulmonaryKnown && t.opt("poisoning") instanceof Boolean;
        poisoning = poisoningKnown && t.optBoolean("poisoning");
        originalPdf = treatmentKnown && t.optBoolean("originalPdf");
    }

    static ExamPolicy current(Context context) { return current(context, null); }

    private static ExamPolicy current(Context context, String account) {
        try {
            AccountClient client = new AccountClient(context);
            JSONObject ticket = new OxfordClinicalOffline(context, client, BookEdition.EXAM)
                    .approval(client.session());
            if (account != null && !account.equals(ticket.getString("account"))) return null;
            return new ExamPolicy(ticket.getJSONObject("policy"));
        } catch (Exception unavailable) { return null; }
    }

    boolean blocked(String section) { return blocked.contains(section); }

    boolean allows(String section) {
        return SECTIONS.contains(section) && !blocked.contains(section)
                && (!"tips-mcqs".equals(section) || !blocked.contains("toacs-tips"));
    }

    static boolean allowed(Context context, String section) {
        ExamPolicy policy = current(context);
        return policy != null && policy.allows(section);
    }

    static boolean allowed(Context context, String section, String account) {
        if (account == null || account.isEmpty()) return false;
        ExamPolicy policy = current(context, account);
        return policy != null && policy.allows(section);
    }

    boolean allowsTreatment(String system) {
        return treatmentEnabled && (("neurology".equals(system) && neurology)
                || ("cardiology".equals(system) && cardiology)
                || ("gastroenterology".equals(system) && gastroenterology)
                || ("pulmonary".equals(system) && pulmonary)
                || ("poisoning".equals(system) && poisoning));
    }

    /** Shared fail-closed visibility rule for the search and download shortcuts. */
    boolean allowsDiscovery(String scope) {
        if ("treatment".equals(scope)) return anyTreatment();
        if ("cmdt-original".equals(scope)) return allows("cmdt-2026") && originalPdf;
        if (scope != null && scope.startsWith("treatment-"))
            return allowsTreatment(scope.substring("treatment-".length()));
        return allows(scope);
    }

    boolean anyTreatment() {
        return allowsTreatment("neurology") || allowsTreatment("cardiology")
                || allowsTreatment("gastroenterology") || allowsTreatment("pulmonary")
                || allowsTreatment("poisoning");
    }

    static boolean treatment(Context context, String system) {
        ExamPolicy policy = current(context);
        return policy != null && policy.allowsTreatment(system);
    }

    static boolean originalPdf(Context context) { return originalPdf(context, null); }

    static boolean originalPdf(Context context, String account) {
        ExamPolicy policy = current(context, account);
        return policy != null && policy.allows("cmdt-2026") && policy.originalPdf;
    }

    static boolean copy(Context context) {
        ExamPolicy policy = current(context);
        return policy != null && policy.copyMcq && policy.allows("tips-mcqs");
    }

    static boolean whatsapp(Context context) {
        ExamPolicy policy = current(context);
        return policy != null && policy.whatsappMcq && policy.allows("tips-mcqs");
    }
}
