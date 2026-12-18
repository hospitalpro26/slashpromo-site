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
        return allowed + " of " + ExamPolicy.SECTIONS.size() + " sections allowed\n" + sharing;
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
        Set<String> blocked = new HashSet<>();
        for (String slug : ExamPolicy.SECTIONS) if (saved.blocked(slug)) blocked.add(slug);
        java.util.Map<String, Switch> controls = new java.util.LinkedHashMap<>();
        for (String slug : ExamPolicy.SECTIONS)
            controls.put(slug, toggle(sections, title(slug), "exam-section-" + slug, !blocked.contains(slug)));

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
            hint.setText(blocked.contains(TIPS) || blocked.contains(QUIZ)
                    ? "MCQs are blocked. These sharing settings will apply only if you allow MCQs again."
                    : "Each action needs an internet connection to verify permission. Text can be forwarded once shared.");
        };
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
            save.accept(OxfordClinicalService.changes("expectedRevision", saved.revision, "blocked", denied,
                    "copyMcq", copy.isChecked(), "whatsappMcq", whatsapp.isChecked()));
        }).setTag("exam-save");
        button(owner.body, "Cancel", false, owner::refresh);
    }
}
