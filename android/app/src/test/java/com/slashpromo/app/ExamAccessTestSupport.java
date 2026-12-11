package com.slashpromo.app;

import android.content.Context;

/** Explicit global exam authorization for tests whose subject is an individual book. */
final class ExamAccessTestSupport {
    static void grant(Context context) throws Exception {
        grant(context, BookOfflineAccessTest.ACCOUNT, BookOfflineAccessTest.SESSION);
    }

    static void grant(Context context, String account, String session) throws Exception {
        new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM)
                .accept(account, 1, session);
    }

    static void revoke(Context context) {
        new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM).revoke();
    }

    private ExamAccessTestSupport() {}
}
