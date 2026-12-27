package com.slashpromo.app;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.PersistableBundle;
import android.widget.LinearLayout;
import org.json.JSONException;
import org.json.JSONObject;
import com.slashpromo.app.TipsQuizBank.Item;
import com.slashpromo.app.TipsQuizBank.Set;

/** Each action exports only the visible question, after a fresh check for this member. */
final class TipsQuizExport {
    private TipsQuizExport() { }

    enum Action {
        COPY, WHATSAPP;
        boolean enabled(TipsActivity host) {
            return this == COPY ? ExamPolicy.copy(host) : ExamPolicy.whatsapp(host);
        }
    }

    static void buttons(TipsActivity host, LinearLayout card, int view, Set set, Item item, boolean answered) {
        String account = host.approvedAccount, token = host.approvedSession;
        for (Action action : Action.values()) {
            if (!action.enabled(host)) continue;
            String label = action == Action.COPY ? "Copy MCQ as text" : "Share MCQ on WhatsApp";
            OwnerUi.button(card, label, false,
                    () -> verify(host, view, account, token, action, set, item, answered));
        }
    }

    private static boolean current(TipsActivity host, int view, String account, String token, Action action) {
        return host.canRead(view) && account.equals(host.approvedAccount) && token.equals(host.approvedSession)
                && token.equals(host.client.session()) && ExamPolicy.allowed(host, "tips-mcqs", account)
                && action.enabled(host);
    }

    private static void verify(TipsActivity host, int view, String account, String token, Action action,
                               Set set, Item item, boolean answered) {
        if (host.busy || !current(host, view, account, token, action)) return;
        host.message("Checking sharing permission…");
        // ShortCaseScreen.call sends a non-cached AccountClient.request and rejects stale views and sessions.
        host.call(BookEdition.EXAM.access, null, result -> {
            if (!current(host, view, account, token, action)) return;
            if (result == null || result.status == 429 || result.status >= 500) {
                host.message("Connect to the internet and try again to verify sharing permission.");
                return;
            }
            ExamPolicy local = ExamPolicy.current(host);
            if (local == null || !permitted(result, account, local.revision, action)) {
                if (result.status == 403 || result.ok() && !"approved".equals(result.body.optString("status"))) {
                    ExamAccess.revoke(host);
                } else if (result.ok() && account.equals(result.body.optString("accountId"))) {
                    try {
                        new OxfordClinicalOffline(host, host.client, BookEdition.EXAM).updateExamPolicy(result.body, token);
                    } catch (Exception invalid) { /* Never export without a matching policy. */ }
                }
                host.screen("TOACS at Your Tips · MCQs");
                host.message("Sharing could not be verified. Check your exam permissions.");
                OwnerUi.button(host.body, "Check access", true, host::refresh);
                return;
            }
            host.message("");
            String text = format(set, item, answered);
            if (action == Action.COPY) copy(host, text);
            else whatsapp(host, text);
        });
    }

    static boolean permitted(AccountClient.Result result, String account, int revision, Action action) {
        if (result == null || !result.ok() || result.body == null || !account.matches("[a-f0-9]{32}")) return false;
        JSONObject access = result.body;
        if (!"approved".equals(access.optString("status")) || !Boolean.TRUE.equals(access.opt("googleLinked"))
                || !account.equals(access.optString("accountId"))) return false;
        try {
            ExamPolicy fresh = new ExamPolicy(access.getJSONObject("policy"));
            return fresh.revision == revision && fresh.allows("tips-mcqs")
                    && (action == Action.COPY ? fresh.copyMcq : fresh.whatsappMcq);
        } catch (JSONException invalid) { return false; }
    }

    static String format(Set set, Item item, boolean answered) {
        StringBuilder text = new StringBuilder("TOACS at Your Tips · ").append(set.title())
                .append("\n\n").append(item.stem).append('\n');
        for (int i = 0; i < item.options.length; i++)
            text.append('\n').append((char) ('A' + i)).append(". ").append(item.options[i]);
        if (answered) {
            text.append("\n\nAnswer · ").append((char) ('A' + item.answer)).append(". ").append(item.options[item.answer])
                    .append("\n").append(item.explanation)
                    .append("\n\n").append(item.topic).append(" · ").append(set.scopeLabel(item.station))
                    .append(set==Set.FUNDUS?"\n"+item.reference:" · PDF p. "+item.page);
        }
        return text.append("\n\nExam revision only. Check current guidance before prescribing.").toString();
    }

    private static void copy(TipsActivity host, String text) {
        ClipboardManager clipboard = host.getSystemService(ClipboardManager.class);
        if (clipboard != null) {
            ClipData clip = ClipData.newPlainText("TOACS MCQ", text);
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
            try {
                clipboard.setPrimaryClip(clip);
                host.message("MCQ copied.");
                return;
            } catch (SecurityException unavailable) { /* Clipboard access may be disabled on this device. */ }
        }
        host.message("Clipboard access is unavailable on this device.");
    }

    private static void whatsapp(TipsActivity host, String text) {
        for (String app : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
            try {
                host.startActivity(new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(app)
                        .putExtra(Intent.EXTRA_TEXT, text));
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) { /* Try WhatsApp Business. */ }
        }
        host.message("WhatsApp and WhatsApp Business are unavailable on this device.");
    }
}
