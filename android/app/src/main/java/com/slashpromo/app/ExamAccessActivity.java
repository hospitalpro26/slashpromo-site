package com.slashpromo.app;

import android.content.Intent;

/** Complete Google registration before redeeming the one-time exam password. */
public final class ExamAccessActivity extends BookApprovalActivity {
    @Override BookEdition book() { return BookEdition.EXAM; }
    @Override boolean showOfflineNotice() { return false; }
    @Override void clearBook() { clearContent(); }

    @Override void signIn() {
        screen("Exam Preparation · Account required");
        message("Register or sign in with Google to continue.");
        OwnerUi.text(body, "The owner will give you one personal password for Exam Preparation. Enter it once to open all permitted sections.", 16, OwnerUi.INK, false);
        OwnerUi.button(body, "Continue with Google", true,
                () -> startActivity(new Intent(this, AccountPreviewActivity.class).putExtra("examGoogle", true)));
    }

    @Override void approved(String account, String token) {
        // Do not return to study content unless the device-bound grant was saved.
        if (!ExamAccess.approved(this)) {
            screen("Exam Preparation · Access");
            message("Approval was confirmed, but access could not be saved on this device. Please retry.");
            OwnerUi.button(body, "Retry access check", true, this::refresh);
            return;
        }
        setResult(RESULT_OK);
        finish();
    }
}
