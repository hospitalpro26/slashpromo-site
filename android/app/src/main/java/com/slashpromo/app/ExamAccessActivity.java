package com.slashpromo.app;

import android.content.Intent;

/** A member must complete registration, a personal code and owner approval. */
public final class ExamAccessActivity extends BookApprovalActivity {
    @Override BookEdition book() { return BookEdition.EXAM; }
    @Override boolean showOfflineNotice() { return false; }
    @Override void clearBook() { clearContent(); }

    @Override void signIn() {
        screen("Exam Preparation · Account required");
        message("Register or sign in to your Slashview account to continue.");
        OwnerUi.text(body, "After signing in, enter your personal one-time Exam Preparation password and wait for owner approval. Approved access is remembered on this device for offline study.", 16, OwnerUi.INK, false);
        OwnerUi.button(body, "Register or sign in", true,
                () -> startActivity(new Intent(this, AccountPreviewActivity.class)));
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
