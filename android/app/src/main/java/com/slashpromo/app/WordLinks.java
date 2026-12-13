package com.slashpromo.app;

import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.regex.*;

/** Keep normal paragraph styling and selection while exposing words as accessible links. */
final class WordLinks {
    private static final Pattern NUMERIC = Pattern.compile("[0-9-]+");
    private static final Pattern TOKEN = Pattern.compile("(?i)\\b(?:nisi prius|e\\.g\\.|i\\.e\\.)|[\\p{IsLatin}0-9]+(?:[-'’‐‑][\\p{IsLatin}0-9]+)*");

    static void bind(TextView view, Consumer<String> open) {
        SpannableString s = new SpannableString(view.getText());
        Matcher m = TOKEN.matcher(s);
        while (m.find()) {
            String word = m.group();
            if (NUMERIC.matcher(word).matches()) continue;
            s.setSpan(new ClickableSpan() {
                @Override public void onClick(View widget) { open.accept(word); }
                @Override public void updateDrawState(TextPaint p) { p.setUnderlineText(false); }
            }, m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(s, TextView.BufferType.SPANNABLE);
        view.setHighlightColor(0x6639ccb4);
        view.setMovementMethod(LinkMovementMethod.getInstance());
        view.setOnLongClickListener(v -> {
            TextView copy = new TextView(v.getContext());
            copy.setText(s.toString());
            copy.setTextIsSelectable(true);
            int pad = OwnerUi.dp(v.getContext(),20);
            copy.setPadding(pad,pad,pad,pad);
            android.widget.ScrollView pane = new android.widget.ScrollView(v.getContext());
            pane.addView(copy);
            new android.app.AlertDialog.Builder(v.getContext()).setTitle("Select text")
                    .setView(pane).setPositiveButton("Done",null).show();
            return true;
        });
    }
}
