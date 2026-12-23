package com.slashpromo.app;

import android.content.Context;
import org.json.JSONObject;

/** The protected ECG pack retains its original endpoint and trusted manifest. */
final class TipsEcgPack {
    private TipsEcgPack() {}

    static final TipsProtectedPack DOWNLOAD = new TipsProtectedPack(
            ToacsCategory.TIPS_ECG, R.raw.tipsecg_metadata, "android-ecg-1");

    static JSONObject metadata(Context context) throws Exception {
        return DOWNLOAD.metadata(context);
    }
}
