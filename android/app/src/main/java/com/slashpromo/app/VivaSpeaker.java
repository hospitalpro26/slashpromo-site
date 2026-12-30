package com.slashpromo.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Own the voice only while the user is in the exam. TTS completion can arrive off the UI thread. */
final class VivaSpeaker {
    private final Context context;
    private final BooleanSupplier active;
    private final Consumer<String> finished;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech engine;
    private boolean ready;
    private int instance, sequence;
    private String waiting, utterance;
    private static final String FAILED = "Read aloud is unavailable. Check your English speech settings.";
    private final Runnable timeout = () -> fail();

    VivaSpeaker(Context context, BooleanSupplier active, Consumer<String> finished) {
        this.context = context;
        this.active = active;
        this.finished = finished;
    }

    void speak(String text) {
        stop();
        if (!active.getAsBoolean()) return;
        if (text == null || text.trim().isEmpty() || text.length() > TextToSpeech.getMaxSpeechInputLength()) {
            finished.accept(FAILED);
            return;
        }
        waiting = text;
        if (ready) { play(); return; }
        main.postDelayed(timeout, 10_000);
        if (engine != null) return;
        int generation = ++instance;
        try {
            engine = new TextToSpeech(context.getApplicationContext(),
                    status -> main.post(() -> initialize(generation, status)));
        } catch (RuntimeException error) { fail(); }
    }

    private void initialize(int generation, int status) {
        if (instance != generation || engine == null) return;
        main.removeCallbacks(timeout);
        try {
            if (status != TextToSpeech.SUCCESS || engine.setLanguage(Locale.ENGLISH) < 0) {
                fail();
                return;
            }
            engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { complete(id, ""); }
                @Override public void onError(String id) { complete(id, FAILED); }
            });
            ready = true;
            play();
        } catch (RuntimeException unavailable) { fail(); }
    }

    private void play() {
        if (waiting == null || !active.getAsBoolean()) { stop(); return; }
        String text = waiting;
        waiting = null;
        utterance = "viva-" + (++sequence);
        try {
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utterance) == TextToSpeech.ERROR) fail();
        } catch (RuntimeException error) { fail(); }
    }

    private void complete(String id, String error) {
        main.post(() -> {
            if (id == null || !id.equals(utterance)) return;
            utterance = null;
            if (active.getAsBoolean()) finished.accept(error);
        });
    }

    private void fail() {
        boolean requested = waiting != null || utterance != null;
        release();
        if (requested && active.getAsBoolean()) finished.accept(FAILED);
    }

    void stop() {
        main.removeCallbacks(timeout);
        waiting = utterance = null;
        if (engine != null && ready) engine.stop();
    }

    void release() {
        stop();
        instance++;
        ready = false;
        if (engine != null) {
            engine.shutdown();
            engine = null;
        }
    }
}
