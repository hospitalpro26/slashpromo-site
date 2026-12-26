package com.slashpromo.app;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Stable positions belong to the original text. Pronunciation changes affect speech only. */
final class ReadAloudText {
    static final int LIMIT = 320;
    static List<String> chunks(String input) {
        List<String> out = new ArrayList<>();
        if (input == null) return out;
        String text = input.replace("\u00ad", "").replace("\u200b", "")
                .replaceAll("(?iu)^\\s*page\\s+\\d+\\s+of\\s+\\d+\\s+", "")
                .replaceAll("(?iu)\\s+page\\s+\\d+\\s+of\\s+\\d+\\s*$", "")
                .replaceAll("[\\s\\p{Z}]+", " ").trim();
        if (text.isEmpty()) return out;
        BreakIterator sentences = BreakIterator.getSentenceInstance(Locale.ENGLISH);
        sentences.setText(text);
        int start = sentences.first();
        while (start < text.length()) {
            int end = Math.min(start + LIMIT, text.length());
            if (end < text.length()) {
                int sentence = sentences.preceding(end + 1);
                if (sentence > start) end = sentence;
                else {
                    int space = text.lastIndexOf(' ', end);
                    if (space > start) end = space;
                    else if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
                }
            }
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) out.add(piece);
            start = end;
            while (start < text.length() && text.charAt(start) == ' ') start++;
        }
        return out;
    }

    static String speak(String text) {
        return text.replaceAll("\\bECG\\b", "E C G").replaceAll("\\bMRI\\b", "M R I")
                .replaceAll("\\bCOPD\\b", "C O P D").replaceAll("\\bHbA1c\\b", "H b A one C");
    }

    static int position(int requested, int size) {
        if (size <= 0) return 0;
        return requested == -1 ? size - 1 : Math.max(0, Math.min(size - 1, requested));
    }

    private ReadAloudText() {}
}
