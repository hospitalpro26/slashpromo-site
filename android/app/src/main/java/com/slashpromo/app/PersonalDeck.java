package com.slashpromo.app;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Device-local flashcards. Keep the original array and fields for offline backups.
 *  A legacy card with no schedule is due immediately. Opening a deck never writes it. */
final class PersonalDeck {
    static final String KEY = "offlineStudy.flashcards";
    static final int QUESTION = 2000, ANSWER = 8000, TOPIC = 120;
    private static final int[] DAYS = {1, 3, 7, 14, 30, 60};
    enum Rating {
        AGAIN("Again"), HARD("Hard"), GOOD("Good"), EASY("Easy");
        final String label;
        Rating(String label) { this.label = label; }
    }

    static final class Plan {
        final int step, days;
        Plan(int prior, Rating rating) {
            int start = Math.max(0, Math.min(DAYS.length, prior));
            if (rating == Rating.AGAIN) { step = 0; days = 0; }
            else if (rating == Rating.HARD) { step = start; days = 1; }
            else {
                step = Math.min(DAYS.length, start + (rating == Rating.EASY ? 2 : 1));
                days = DAYS[step - 1];
            }
        }
        String interval() { return days == 0 ? "10 min" : days + (days == 1 ? " day" : " days"); }
        long due(long now) {
            if (days == 0) return now + 600000L;
            Calendar date = Calendar.getInstance();
            date.setTimeInMillis(now);
            date.add(Calendar.DAY_OF_MONTH, days);
            date.set(Calendar.HOUR_OF_DAY, 0);
            date.set(Calendar.MINUTE, 0);
            date.set(Calendar.SECOND, 0);
            date.set(Calendar.MILLISECOND, 0);
            return date.getTimeInMillis();
        }
    }

    private final JSONArray cards;
    PersonalDeck(String raw) throws JSONException {
        cards = new JSONArray(raw);
        for (int i = 0; i < cards.length(); i++) {
            JSONObject card = cards.getJSONObject(i);
            if (!(card.opt("question") instanceof String) || !(card.opt("answer") instanceof String))
                throw new JSONException("Invalid saved flashcard");
        }
    }
    int size() { return cards.length(); }
    String encode() { return cards.toString(); }
    String question(int i) { return cards.optJSONObject(i).optString("question"); }
    String answer(int i) { return cards.optJSONObject(i).optString("answer"); }
    String topic(int i) { return cards.optJSONObject(i).optString("topic").trim(); }
    long due(int i) { return cards.optJSONObject(i).optLong("nextReview", 0); }
    int reviews(int i) { return cards.optJSONObject(i).optInt("reviews", 0); }
    Plan plan(int i, Rating rating) {
        return new Plan(cards.optJSONObject(i).optInt("step", 0), rating);
    }
    void rate(int i, Rating rating, long now) throws JSONException {
        Plan next = plan(i, rating);
        cards.getJSONObject(i).put("nextReview", next.due(now))
                .put("step", next.step).put("reviews", reviews(i) + 1);
    }
    void save(int i, String question, String answer, String topic) throws JSONException {
        question = question.trim(); answer = answer.trim(); topic = topic.trim();
        if (question.isEmpty() || answer.isEmpty() || question.length() > QUESTION ||
                answer.length() > ANSWER || topic.length() > TOPIC)
            throw new JSONException("Invalid flashcard fields");
        JSONObject card = i < 0 ? new JSONObject() : cards.getJSONObject(i);
        card.put("question", question).put("answer", answer).put("topic", topic);
        if (i < 0) cards.put(card);
    }
    void remove(int i) { cards.remove(i); }
    Set<String> topics() {
        Set<String> labels = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < size(); i++) labels.add(topic(i));
        return labels;
    }
    /** null selects all, empty string selects untagged. Keep review order fixed
     *  while grading and put overdue cards before new ones. */
    List<Integer> matching(String filter, boolean dueOnly, long now) {
        List<Integer> found = new ArrayList<>();
        for (int i = 0; i < size(); i++) {
            if (filter != null && !filter.equalsIgnoreCase(topic(i))) continue;
            if (!dueOnly || due(i) <= now) found.add(i);
        }
        found.sort((a,b) -> Long.compare(due(a) == 0 ? now : due(a), due(b) == 0 ? now : due(b)));
        return found;
    }
}
