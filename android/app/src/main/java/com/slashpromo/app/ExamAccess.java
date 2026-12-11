package com.slashpromo.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import java.io.IOException;

/** Exam-wide approval is independent of every book's own approval. */
final class ExamAccess {
    static boolean approved(Context context) {
        AccountClient client = new AccountClient(context);
        try {
            return !new OxfordClinicalOffline(context, client, BookEdition.EXAM)
                    .current(client.session()).isEmpty();
        } catch (Exception locked) { return false; }
    }

    static void requireApproved(Context context) throws IOException {
        if (!approved(context)) throw new IOException("Register or sign in and obtain Exam Preparation approval first.");
    }

    static void revoke(Context context) {
        new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM).revoke();
    }

    static void open(Activity activity) {
        activity.startActivity(new Intent(activity, ExamAccessActivity.class));
    }

    private ExamAccess() { }
}
