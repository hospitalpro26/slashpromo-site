package com.slashpromo.app;

import org.json.JSONObject;
import java.util.regex.Pattern;

/** Certificate presentation only; approved identity and signature data are never changed. */
final class MlcStamp {
    private static final String SPACE = "[ \\t]*";
    private static final String REGISTRATION = "(?:registration|registered|reg\\.?)(?![\\p{L}])"
            + "(?:" + SPACE + "(?:number|no\\.?)(?![\\p{L}]))?";
    private static final String NUMBER = "(?=[A-Za-z0-9./-]*[0-9])[A-Za-z0-9]+"
            + "(?:[./-][A-Za-z0-9]+)*(?![\\p{L}\\p{N}_/-])";
    private static final Pattern LABELLED_REGISTRATION = Pattern.compile(
            "(?<![\\p{L}\\p{N}_/-])P\\.?" + SPACE + "M\\.?" + SPACE + "(?:&" + SPACE + ")?"
            + "D\\.?" + SPACE + "C\\.?(?![\\p{L}\\p{N}])"
            + "(?:" + SPACE + "(?:" + REGISTRATION + "|(?:number|no\\.?)(?![\\p{L}])))?"
            + SPACE + "[:#=/\\-–—]?" + SPACE + "(?:" + NUMBER + ")?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern EMPTY_REGISTRATION = Pattern.compile(
            "(^|[|;•])" + SPACE + REGISTRATION + SPACE + "[:#=\\-]?" + SPACE + "(?=$|[|;•])",
            Pattern.CASE_INSENSITIVE);

    private MlcStamp() {}

    /** Existing drafts have no option and retain their previous stamp-on behavior. */
    static boolean enabled(JSONObject form) {
        if (form == null || !form.has("useStamp")) return true;
        Object value = form.opt("useStamp");
        if (!(value instanceof Boolean))
            throw new IllegalArgumentException("Choose whether to use the approved stamp.");
        return (Boolean) value;
    }

    static String text(JSONObject profile) {
        JSONObject doctor = profile == null ? null : profile.optJSONObject("doctor");
        JSONObject hospital = profile == null ? null : profile.optJSONObject("hospital");
        String registration = value(doctor, "pmdc");
        String printable = clean(value(doctor, "stampText"), registration);
        if (printable.isEmpty()) {
            printable = clean(value(doctor, "name") + "\n" + value(doctor, "designation")
                    + "\n" + value(hospital, "name"), registration);
        }
        return printable;
    }

    /**
     * Remove explicit PMDC/PM&DC registration fragments, not the surrounding doctor
     * or hospital text. An unlabelled registration is removed only as the exact
     * approved identifier with token boundaries, never as part of a longer number
     * or word. Spaces around the approved identifier's separators are accepted.
     * Unknown labelled numeric identifiers are removed too. We do not
     * guess at other free text or inspect/edit the approved signature bitmap.
     */
    private static String clean(String stamp, String registration) {
        Pattern exact = registration.isEmpty() ? null : Pattern.compile(
                "(?<![\\p{L}\\p{N}_/-])" + registrationToken(registration)
                + "(?![\\p{L}\\p{N}_/-])", Pattern.CASE_INSENSITIVE);
        StringBuilder printable = new StringBuilder();
        for (String source : stamp.split("\n", -1)) {
            String line = exact == null ? source : exact.matcher(source).replaceAll(" ");
            line = LABELLED_REGISTRATION.matcher(line).replaceAll(" ");
            line = line.replaceAll("\\(\\s*\\)|\\[\\s*\\]|\\{\\s*\\}", " ");
            line = EMPTY_REGISTRATION.matcher(line).replaceAll("$1");
            line = line.replaceAll("([|;•])\\s*(?:[|;•]\\s*)+", "$1 ")
                    .replaceAll("[ \\t]+", " ")
                    .replaceAll("^[\\s|;•,:=\\-–—]+|[\\s|;•,:=\\-–—]+$", "").trim();
            if (!line.isEmpty()) {
                if (printable.length() > 0) printable.append('\n');
                printable.append(line);
            }
        }
        return printable.toString();
    }

    private static String registrationToken(String registration) {
        String normalized = registration.replaceAll("[ \\t]*([./-])[ \\t]*", "$1");
        StringBuilder token = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            String part = normalized.substring(i, i + 1);
            if ("./-".contains(part)) token.append(SPACE).append(Pattern.quote(part)).append(SPACE);
            else token.append(Pattern.quote(part));
        }
        return token.toString();
    }

    private static String value(JSONObject object, String key) {
        return object == null || object.isNull(key) ? "" : object.optString(key, "")
                .replace("\r\n", "\n").replace('\r', '\n').trim();
    }
}
