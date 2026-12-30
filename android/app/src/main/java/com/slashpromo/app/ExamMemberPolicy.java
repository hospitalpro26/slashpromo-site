package com.slashpromo.app;

import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

/** Edit a member's section preferences independently from their password status. */
final class ExamMemberPolicy {
    private static final String TIPS = "toacs-tips", QUIZ = "tips-mcqs";
    private final ExamPolicy saved;

    private ExamMemberPolicy(ExamPolicy saved) { this.saved = saved; }

    static ExamMemberPolicy read(JSONObject value) {
        if (value == null || !(value.opt("copyMcq") instanceof Boolean) || !(value.opt("whatsappMcq") instanceof Boolean))
            return null;
        try { return new ExamMemberPolicy(new ExamPolicy(value)); }
        catch (JSONException malformed) { return null; }
    }

    static boolean confirmed(JSONObject request, JSONObject response) {
        ExamMemberPolicy result = read(response);
        if (result == null || result.saved.revision != request.optInt("expectedRevision", -1) + 1
                || result.saved.copyMcq != request.optBoolean("copyMcq")
                || result.saved.whatsappMcq != request.optBoolean("whatsappMcq")) return false;
        JSONObject asked = request.optJSONObject("treatment");
        if (asked != null && (!result.saved.treatmentKnown
                || !Boolean.valueOf(result.saved.treatmentEnabled).equals(asked.opt("enabled"))
                || !Boolean.valueOf(result.saved.neurology).equals(asked.opt("neurology"))
                || (asked.has("gastroenterology") && (!result.saved.gastroKnown
                    || !Boolean.valueOf(result.saved.gastroenterology).equals(asked.opt("gastroenterology"))))
                || (asked.has("pulmonary") && (!result.saved.pulmonaryKnown
                    || !Boolean.valueOf(result.saved.pulmonary).equals(asked.opt("pulmonary"))))
                || (asked.has("poisoning") && (!result.saved.poisoningKnown
                    || !Boolean.valueOf(result.saved.poisoning).equals(asked.opt("poisoning"))))
                || !Boolean.valueOf(result.saved.cardiology).equals(asked.opt("cardiology"))
                || !Boolean.valueOf(result.saved.originalPdf).equals(asked.opt("originalPdf")))) return false;
        JSONArray blocked = request.optJSONArray("blocked");
        if (blocked == null) return false;
        Set<String> expected = new HashSet<>();
        for (int i = 0; i < blocked.length(); i++) expected.add(blocked.optString(i));
        for (String slug : ExamPolicy.SECTIONS) if (result.saved.blocked(slug) != expected.contains(slug)) return false;
        return true;
    }

    String summary() {
        int allowed = 0;
        for (String slug : ExamPolicy.SECTIONS) if (saved.allows(slug)) allowed++;
        String sharing = !saved.allows(QUIZ) ? "MCQs blocked"
                : "Copy " + (saved.copyMcq ? "on" : "off") + " · WhatsApp " + (saved.whatsappMcq ? "on" : "off");
        int systems = 0;
        for (String slug : TreatmentSearch.SYSTEMS) if (saved.allowsTreatment(slug)) systems++;
        String treatment = saved.treatmentEnabled
                ? "Treatment · " + systems + " of " + TreatmentSearch.SYSTEMS.size() + " systems"
                : "Treatment blocked";
        return allowed + " of " + ExamPolicy.SECTIONS.size() + " exam sections allowed\n" + sharing
                + "\n" + treatment + " · CMDT PDF " + (saved.originalPdf && saved.allows("cmdt-2026") ? "on" : "off");
    }

    private static String title(String slug) {
        switch (slug) {
            case "fcps-toacs": return "FCPS II TOACS";
            case "clinical-cases": return "Clinical Cases";
            case "diagnostic-criteria": return "Diagnostic Criteria";
            case "tuberculosis": return "Tuberculosis";
            case "hepatology": return "Hepatology";
            case "short-cases": return "Short Cases in Clinical Medicine";
            case "long-cases": return "Long Cases in Clinical Medicine";
            case "oxford-clinical": return "Oxford Handbook of Clinical Medicine";
            case "cmdt-2026": return "CMDT 2026 and MCQs";
            case "davidson-24": return "Davidson’s Medicine, 24th edition";
            case TIPS: return "TOACS at Your Tips";
            case QUIZ: return "TOACS at Your Tips MCQs";
            default: return slug;
        }
    }

    private static Switch toggle(LinearLayout card, String label, String tag, boolean checked) {
        Switch control = new Switch(card.getContext());
        control.setTag(tag);
        control.setSaveEnabled(false);
        control.setTextSize(15);
        control.setTextColor(INK);
        control.setMinHeight(dp(card.getContext(), 56));
        control.setSwitchPadding(dp(card.getContext(), 12));
        control.setText(label);
        control.setChecked(checked);
        card.addView(control, -1, -2);
        return control;
    }

    void show(ExamOwnerActivity owner, String email, Consumer<JSONObject> save) {
        LinearLayout sections = card(owner.body);
        text(sections, email, 17, INK, true);
        gap(sections, 10);
        text(sections, "Allowed sections", 19, INK, true);
        text(sections, "Turn a section off to block it for this member. Blocking TOACS at Your Tips also blocks its MCQs.", 14, MUTED, false);
        text(sections, "Clinical Cases also controls AI Viva Examiner.", 14, MUTED, false);
        Set<String> blocked = new HashSet<>();
        for (String slug : ExamPolicy.SECTIONS) if (saved.blocked(slug)) blocked.add(slug);
        java.util.Map<String, Switch> controls = new java.util.LinkedHashMap<>();
        for (String slug : ExamPolicy.SECTIONS)
            controls.put(slug, toggle(sections, title(slug), "exam-section-" + slug, !blocked.contains(slug)));

        LinearLayout treatment = card(owner.body);
        text(treatment, "Latest Treatment & Guidelines", 18, INK, true);
        gap(treatment, 6);
        text(treatment, "One exam password also opens the systems you allow on Home. Turning the section off keeps your system choices.", 14, MUTED, false);
        Switch enabled = toggle(treatment, "Allow treatment summaries", "treatment-enabled", saved.treatmentEnabled);
        Switch neuro = toggle(treatment, "Neurology", "treatment-neurology", saved.neurology);
        Switch cardio = toggle(treatment, "Cardiology", "treatment-cardiology", saved.cardiology);
        Switch gastro = toggle(treatment, "Gastroenterology", "treatment-gastroenterology", saved.gastroenterology);
        Switch pulmonary = toggle(treatment, TreatmentSearch.systemTitle("pulmonary"), "treatment-pulmonary", saved.pulmonary);
        Switch poisoning = toggle(treatment, TreatmentSearch.systemTitle("poisoning"), "treatment-poisoning", saved.poisoning);
        gap(treatment, 10);
        text(treatment, "Original book access", 16, INK, true);
        text(treatment, "Off by default. Allow CMDT 2026 above and enable this separately to let this member download and read the full original PDF.", 14, MUTED, false);
        Switch original = toggle(treatment, "Allow original CMDT PDF", "treatment-original", saved.originalPdf);
        enabled.setEnabled(saved.treatmentKnown);
        if (!saved.treatmentKnown) text(treatment, "Refresh online to manage treatment permissions.", 14, AMBER, false);

        LinearLayout sharing = card(owner.body);
        text(sharing, "TOACS at Your Tips MCQs", 18, INK, true);
        gap(sharing, 6);
        TextView hint = text(sharing, "", 14, MUTED, false);
        Switch copy = toggle(sharing, "Copy MCQ as text", "exam-copy", saved.copyMcq);
        Switch whatsapp = toggle(sharing, "Share MCQ on WhatsApp", "exam-whatsapp", saved.whatsappMcq);
        Runnable update = () -> {
            for (String slug : ExamPolicy.SECTIONS) {
                Switch control = controls.get(slug);
                boolean inherited = QUIZ.equals(slug) && blocked.contains(TIPS);
                boolean allowed = !inherited && !blocked.contains(slug);
                control.setEnabled(!inherited);
                control.setChecked(allowed);
                control.setText(title(slug) + "\n" + (allowed ? "Allowed" : "Blocked"));
                control.setTextColor(allowed ? TEAL : RED);
            }
            neuro.setEnabled(enabled.isChecked());
            cardio.setEnabled(enabled.isChecked());
            gastro.setEnabled(saved.gastroKnown && enabled.isChecked());
            pulmonary.setEnabled(saved.pulmonaryKnown && enabled.isChecked());
            poisoning.setEnabled(saved.poisoningKnown && enabled.isChecked());
            original.setEnabled(saved.treatmentKnown && !blocked.contains("cmdt-2026"));
            hint.setText(blocked.contains(TIPS) || blocked.contains(QUIZ)
                    ? "MCQs are blocked. These sharing settings will apply only if you allow MCQs again."
                    : "Each action needs an internet connection to verify permission. Text can be forwarded once shared.");
        };
        enabled.setOnCheckedChangeListener((view, value) -> update.run());
        update.run();
        for (String slug : ExamPolicy.SECTIONS) {
            Switch control = controls.get(slug);
            control.setOnCheckedChangeListener((button, checked) -> {
                if (!button.isEnabled() || checked == !blocked.contains(slug)) return;
                if (checked) blocked.remove(slug); else blocked.add(slug);
                update.run();
            });
        }
        button(owner.body, "Save permissions", true, () -> {
            JSONArray denied = new JSONArray();
            for (String slug : ExamPolicy.SECTIONS) if (blocked.contains(slug)) denied.put(slug);
            JSONObject payload = OxfordClinicalService.changes("expectedRevision", saved.revision, "blocked", denied,
                    "copyMcq", copy.isChecked(), "whatsappMcq", whatsapp.isChecked());
            if (saved.treatmentKnown) {
                try {
                    payload.put("treatment", OxfordClinicalService.changes("enabled", enabled.isChecked(),
                            "neurology", neuro.isChecked(), "cardiology", cardio.isChecked(), "originalPdf", original.isChecked()));
                    if (saved.gastroKnown)
                        payload.getJSONObject("treatment").put("gastroenterology", gastro.isChecked());
                    if (saved.pulmonaryKnown)
                        payload.getJSONObject("treatment").put("pulmonary", pulmonary.isChecked());
                    if (saved.poisoningKnown)
                        payload.getJSONObject("treatment").put("poisoning", poisoning.isChecked());
                } catch (JSONException invalid) { owner.message("Could not prepare permissions."); return; }
            }
            save.accept(payload);
        }).setTag("exam-save");
        button(owner.body, "Cancel", false, owner::refresh);
    }
}
