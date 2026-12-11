package com.slashpromo.app;

import android.content.Context;

/** Account/session-bound offline grant; never stores the member's one-time code. */
final class TipsAccess {
    static boolean approved(Context context) {
        AccountClient client = new AccountClient(context);
        try {
            return !new OxfordClinicalOffline(context, client, BookEdition.TIPS)
                    .current(client.session()).isEmpty();
        } catch (Exception locked) { return false; }
    }
    private TipsAccess() {}
}
