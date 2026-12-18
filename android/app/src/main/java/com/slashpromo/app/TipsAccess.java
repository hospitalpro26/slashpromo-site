package com.slashpromo.app;

import android.content.Context;

/** Account/session-bound offline grant; never stores the member's one-time code. */
final class TipsAccess {
    static boolean approved(Context context) {
        return ExamPolicy.allowed(context, "toacs-tips");
    }
    private TipsAccess() {}
}
