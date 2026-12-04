package com.slashpromo.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Certificate data only. Identity and the hospital are always taken from the approved profile. */
final class MlcForm {
    static final String[][] FIELDS = {
        {"certificateNumber", "Official MLC / register number"},
        {"certificateDate", "Certificate date"},
        {"policeStation", "Police station / S.H.O."},
        {"patientName", "Name of injured person"},
        {"age", "Age (include units)"}, {"sex", "Sex"}, {"caste", "Caste"},
        {"address", "Address"}, {"identification1", "Identification mark 1"},
        {"identification2", "Identification mark 2"}, {"broughtBy", "Brought by"},
        {"policeReference", "Police reference / P.S. number"},
        {"policeReferenceDate", "Police reference date"},
        {"incidentDate", "Date of incident"}, {"incidentTime", "Time of incident"},
        {"arrivalDate", "Date of arrival"}, {"arrivalTime", "Time of arrival"},
        {"history", "History as reported"}, {"investigations", "Investigations"},
        {"opinion", "Additional medical opinion / remarks"}
    };
    static final String[][] INJURY_FIELDS = {
        {"description", "Description of injury"}, {"nature", "Nature of injury"},
        {"weapon", "Kind of weapon"}, {"duration", "Duration of injury"}
    };
    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }
    static JSONObject empty() throws Exception {
        JSONObject form = new JSONObject();
        for (String[] field : FIELDS) form.put(field[0], "");
        form.put("certificateDate", today());
        form.put("useStamp", true);
        form.put("injuries", new JSONArray().put(new JSONObject()));
        return form;
    }
    static boolean multiline(String key) {
        return key.equals("address") || key.equals("history") || key.equals("investigations")
            || key.equals("opinion") || key.equals("description");
    }
    static int limit(String key) { return key.equals("certificateNumber") ? 96 : multiline(key) ? 12000 : 250; }
    static boolean date(String key) { return key.endsWith("Date"); }
    static boolean time(String key) { return key.endsWith("Time"); }
    static JSONObject copy(JSONObject object) throws Exception { return new JSONObject(object.toString()); }
    static List<String> errors(JSONObject form, boolean issue) {
        List<String> errors = new ArrayList<>();
        if (form == null) { errors.add("Enter the certificate information."); return errors; }
        try { MlcStamp.enabled(form); }
        catch (IllegalArgumentException invalidStampChoice) { errors.add(invalidStampChoice.getMessage()); }
        if (form.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 160000)
            errors.add("The certificate is too large. Shorten the entries before saving.");
        for (String[] field : FIELDS) {
            String value = form.optString(field[0], "").trim();
            if (value.length() > limit(field[0])) errors.add(field[1] + " is too long.");
            if (!value.isEmpty() && date(field[0]) && !validDate(value))
                errors.add(field[1] + " must use YYYY-MM-DD.");
            if (!value.isEmpty() && time(field[0]) && !value.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))
                errors.add(field[1] + " must use 24-hour HH:MM.");
        }
        JSONArray injuries = form.optJSONArray("injuries");
        if (injuries == null || injuries.length() == 0) errors.add("Add at least one injury entry.");
        else if (injuries.length() > 100) errors.add("A certificate supports up to 100 injury entries.");
        else for (int i = 0; i < injuries.length(); i++) {
            JSONObject injury = injuries.optJSONObject(i);
            if (injury == null) { errors.add("Check injury " + (i + 1) + "."); continue; }
            for (String[] field : INJURY_FIELDS) {
                String value = injury.optString(field[0], "").trim();
                if (value.length() > limit(field[0])) errors.add("Injury " + (i + 1) + ": " + field[1] + " is too long.");
                if (issue && value.isEmpty()) errors.add("Injury " + (i + 1) + ": enter " + field[1].toLowerCase(Locale.ROOT) + ".");
            }
        }
        if (issue) {
            String[] required = {"certificateNumber", "certificateDate", "policeStation", "patientName", "age",
                "sex", "address", "identification1", "identification2", "broughtBy", "arrivalDate", "arrivalTime", "history"};
            for (String key : required) if (form.optString(key, "").trim().isEmpty())
                for (String[] field : FIELDS) if (field[0].equals(key)) errors.add("Enter " + field[1].toLowerCase(Locale.ROOT) + ".");
            if ("Police".equalsIgnoreCase(form.optString("broughtBy")) && form.optString("policeReference").trim().isEmpty())
                errors.add("Enter the police reference for a police referral.");
            if (validDate(form.optString("certificateDate")) && validDate(form.optString("arrivalDate"))
                && form.optString("certificateDate").compareTo(form.optString("arrivalDate")) < 0)
                errors.add("Certificate date cannot precede arrival.");
        }
        return errors;
    }
    private static boolean validDate(String value) {
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return false;
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setLenient(false);
        try { return format.format(format.parse(value)).equals(value); }
        catch (ParseException e) { return false; }
    }
    static String fileName(JSONObject form, boolean draft) {
        String number = form.optString("certificateNumber", "draft").replaceAll("[^A-Za-z0-9_-]", "_");
        if (number.isEmpty()) number = "draft";
        if (number.length() > 70) number = number.substring(0, 70);
        // Patient names never become filenames or external storage metadata.
        return "MLC_" + number + (draft ? "_UNSIGNED_DRAFT" : "") + ".pdf";
    }
}
