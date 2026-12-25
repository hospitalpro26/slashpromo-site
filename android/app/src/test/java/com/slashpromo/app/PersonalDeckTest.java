package com.slashpromo.app;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONException;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.slashpromo.app.PersonalDeck.Rating.*;

public class PersonalDeckTest {
    private static final String OLD = "[{\"question\":\"Front\",\"answer\":\"Back\",\"extra\":7}]";
    private static long at(int day, int hour) {
        Calendar date = Calendar.getInstance();
        date.clear();date.set(2026,Calendar.DECEMBER,day,hour,0);
        return date.getTimeInMillis();
    }
    @Test public void legacyDeckNeedsNoConversionAndPreservesUnknownFields() throws Exception {
        PersonalDeck deck = new PersonalDeck(OLD);
        assertEquals(Collections.singletonList(0), deck.matching("",true,at(25,16)));
        assertEquals("Front",deck.question(0)); assertEquals("Back",deck.answer(0));
        deck.rate(0,GOOD,at(25,16));
        deck.save(0,"Updated","New answer","Kidney");
        PersonalDeck restored = new PersonalDeck(deck.encode());
        assertEquals(at(26,0), restored.due(0));
        assertEquals(1,restored.reviews(0));
        assertEquals("Updated",restored.question(0)); assertEquals("New answer",restored.answer(0));
        assertEquals(7,new JSONArray(restored.encode()).getJSONObject(0).getInt("extra"));
        restored.remove(0); assertEquals("[]",restored.encode());
    }
    @Test public void gradesUseLocalMidnightsAndResetAfterMisses() throws Exception {
        PersonalDeck deck = new PersonalDeck(OLD);
        long now=at(25,16);
        assertEquals(at(28,0),deck.plan(0,EASY).due(now));
        deck.rate(0,GOOD,now);
        assertTrue(deck.matching(null,true,at(25,23)).isEmpty());
        assertEquals(1,deck.matching(null,true,at(26,0)).size());
        deck.rate(0,HARD,at(26,9));
        assertEquals(at(27,0),deck.due(0));
        assertEquals(3,deck.plan(0,GOOD).days);
        assertEquals(7,deck.plan(0,EASY).days);
        for (int i=0;i<12;i++)deck.rate(0,EASY,now);
        assertEquals(60,deck.plan(0,EASY).days);
        deck.rate(0,AGAIN,now);
        assertEquals(now+600000L,deck.due(0));
        assertTrue(deck.matching(null,true,now+599999L).isEmpty());
        assertEquals(1,deck.matching(null,true,now+600000L).size());
        assertEquals(1,deck.plan(0,GOOD).days);
    }
    @Test public void topicsAreCaseInsensitiveAndOverdueCardsComeFirst() throws Exception {
        PersonalDeck deck = new PersonalDeck(OLD);
        deck.save(-1,"Q","A","  ECG ");
        deck.save(-1,"Other","Answer","ecg");
        deck.rate(2,GOOD,at(21,7));
        assertEquals(Arrays.asList(2,1),deck.matching("ECG",true,at(25,16)));
        assertEquals(2,deck.topics().size());
        assertEquals(3,deck.matching(null,false,at(25,16)).size());
        assertEquals(1,deck.matching("",false,at(25,16)).size());
        deck.rate(1,HARD,at(25,16));
        assertEquals(Collections.singletonList(2),deck.matching("ecg",true,at(25,16)));
    }
    @Test(expected=JSONException.class) public void malformedCardsAreNeverSilentlyReplaced() throws Exception {
        new PersonalDeck("[{\"question\":\"Missing answer\"}]");
    }
    @Test public void invalidEditsLeaveOriginalIntact() throws Exception {
        PersonalDeck deck = new PersonalDeck(OLD);
        try { deck.save(0," ","A","Topic"); fail(); } catch (JSONException expected) {}
        assertEquals("Front",deck.question(0)); assertEquals("Back",deck.answer(0));
    }
}
