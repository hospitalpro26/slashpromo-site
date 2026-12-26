package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.View;
import android.widget.*;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** A local, single-session reader. Android TTS gets just the current spoken passage.
 * An approved study PDF never runs in the background or writes a transcript. */
final class ReadAloud {
    private static ReadAloud current;
    private static final String NO_VOICE = "Install an offline voice in Android text-to-speech settings, then reopen Read aloud.";
    private static final float[] RATES = {.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
    private static final int[] MINUTES = {0, 10, 15, 30, 45, 60, 90};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Activity host;
    private final SharedPreferences prefs;
    private final String key;
    private final File source, index;
    private final int total, start;
    private final BooleanSupplier access;
    private final IntConsumer go;
    private final AudioManager audio;
    private final ArrayList<Voice> voices = new ArrayList<>();
    private final boolean personal;
    private TextToSpeech engine;
    private AlertDialog window;
    private TextView status, passage, position;
    private Button play, previous, next, resume;
    private Spinner voice, speed, timer;
    private List<String> chunks = Collections.emptyList();
    private int page, part, sequence, loaded = -1, pending;
    private boolean running, closed, focus, registered, completed;
    private String utterance;
    private long deadline;

    static void library(Activity host, File pdf, File index, String id, int page, int total,
                        BooleanSupplier access, IntConsumer go) {
        new ReadAloud(host, pdf, index, "personal." + id, page, total, access, go).show();
    }

    static void study(BookApprovalActivity host, File pdf, int page, int total, int generation,
                      BooleanSupplier allowed, IntConsumer go) {
        String account = host.approvedAccount;
        new ReadAloud(host, pdf, null, host.book().slug + "." + account, page, total,
                () -> host.canRead(generation) && !account.isEmpty() && account.equals(host.approvedAccount)
                        && allowed.getAsBoolean(), go).show();
    }

    static void stop(Activity host) {
        if (current != null && current.host == host) current.dismiss();
    }
    static boolean playingPersonal() {
        return current != null && current.personal && current.running;
    }
    static void pausePersonal() {
        if (playingPersonal()) current.pause("Paused");
    }

    private ReadAloud(Activity host, File pdf, File index, String id, int page, int total,
                      BooleanSupplier access, IntConsumer go) {
        this.host = host;
        this.source = pdf;
        this.index = index;
        personal = index != null;
        this.key = id + ".";
        this.start = this.page = page; // Zero-based PDF pages throughout.
        this.total = total;
        this.access = access;
        this.go = go;
        prefs = host.getSharedPreferences("readAloud", Context.MODE_PRIVATE);
        audio = host.getSystemService(AudioManager.class);
    }

    private boolean allowed() {
        return !closed && !host.isDestroyed() && !host.isFinishing()
                && AppLock.get(host).open() && access.getAsBoolean();
    }

    private void show() {
        if (!allowed()) return;
        if (current != null) current.dismiss();
        current = this;
        ScrollView scroll = new ScrollView(host);
        LinearLayout panel = OwnerUi.column(host);
        scroll.addView(panel);
        int pad = OwnerUi.dp(host, 18);
        panel.setPadding(pad, pad, pad, pad);
        panel.setBackgroundColor(OwnerUi.BACKGROUND);
        position = OwnerUi.text(panel, "PDF page " + (start + 1) + " of " + total, 17, OwnerUi.NAVY, true);
        OwnerUi.gap(panel, 6);
        status = OwnerUi.text(panel, "Finding downloaded voices…", 14, OwnerUi.TEAL, true);
        OwnerUi.gap(panel, 10);
        passage = OwnerUi.text(panel, "Continuous reading starts on this page.", 16, OwnerUi.INK, false);
        passage.setBackground(OwnerUi.background(host, OwnerUi.MINT, 12, 0));
        passage.setPadding(pad, pad, pad, pad);
        play = OwnerUi.button(panel, "Play from this page", true, this::toggle);
        play.setEnabled(false);
        int saved = prefs.getInt(key + "page", -1);
        int offset = Math.max(0, prefs.getInt(key + "part", 0));
        resume = OwnerUi.button(panel, "Resume · PDF page " + (saved + 1), false,
                () -> { if (begin()) load(saved, offset); });
        resume.setVisibility(saved >= 0 && saved < total && (saved != start || offset > 0) ? View.VISIBLE : View.GONE);
        resume.setEnabled(false);
        LinearLayout row = OwnerUi.row(host);
        panel.addView(row);
        previous = OwnerUi.button(row, "Previous", false, () -> skip(-1));
        next = OwnerUi.button(row, "Next", false, () -> skip(1));
        for (Button b : new Button[]{previous, next}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            params.setMargins(2, 8, 2, 8);
            b.setLayoutParams(params);
            b.setEnabled(false);
        }
        voice = spinner(panel, "Offline voice", new String[]{"Checking…"}, 0);
        speed = spinner(panel, "Reading speed", new String[]{"0.5×","0.75×","1×","1.25×","1.5×","1.75×","2×"},
                Math.min(RATES.length - 1, Math.max(0, prefs.getInt("speed", 2))));
        timer = spinner(panel, "Sleep timer", new String[]{"Off","10 minutes","15 minutes","30 minutes",
                "45 minutes","60 minutes","90 minutes"}, 0);
        timer.setOnItemSelectedListener(selection(() -> {
            deadline = 0;
            if (running) startTimer();
        }));
        speed.setOnItemSelectedListener(selection(this::changeVoice));
        OwnerUi.gap(panel, 10);
        OwnerUi.text(panel, personal ? "Uses your phone’s speech engine. Playback stops at app lock. Scans use the imported OCR text."
                : "Uses your phone’s speech engine. Keep this approved reader open to listen.", 13, OwnerUi.MUTED, false);
        OwnerUi.text(panel, "Check numbers, symbols and tables against the original PDF.", 13, OwnerUi.MUTED, false);
        window = new AlertDialog.Builder(host).setTitle("Read aloud").setView(scroll)
                .setPositiveButton("View PDF", (d, w) -> {
                    if (allowed()) { int target = page; dismiss(); go.accept(target); }
                }).setNegativeButton("Close", null).create();
        window.setOnDismissListener(d -> close());
        ScreenshotPolicy.apply(host, window.getWindow());
        window.show();
        try {
            engine = new TextToSpeech(host.getApplicationContext(), code -> main.post(() -> init(code)));
            main.postDelayed(() -> { if (!closed && voices.isEmpty()) status.setText(NO_VOICE); }, 8000);
        } catch (RuntimeException e) { status.setText(NO_VOICE); }
        main.post(guard);
    }

    private Spinner spinner(LinearLayout parent, String label, String[] items, int index) {
        OwnerUi.gap(parent, 6);
        OwnerUi.label(parent, label);
        Spinner result = new Spinner(host);
        result.setContentDescription(label);
        result.setAdapter(new ArrayAdapter<>(host, android.R.layout.simple_spinner_dropdown_item, items));
        result.setSelection(index);
        parent.addView(result, -1, OwnerUi.dp(host, 48));
        return result;
    }

    private AdapterView.OnItemSelectedListener selection(Runnable action) {
        return new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> v, View child, int index, long id) { action.run(); }
            @Override public void onNothingSelected(AdapterView<?> v) {}
        };
    }

    private void init(int code) {
        if (!allowed()) return;
        try {
            if (code != TextToSpeech.SUCCESS || engine == null) { status.setText(NO_VOICE); return; }
            for (Voice v : engine.getVoices()) {
                if (v != null && !v.isNetworkConnectionRequired() && v.getLocale() != null
                        && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)))
                    voices.add(v);
            }
            if (voices.isEmpty()) { status.setText(NO_VOICE); return; }
            voices.sort(Comparator.comparingInt((Voice v) -> v.getLocale().getLanguage().equals("en") ? 0 : 1)
                    .thenComparing(v -> v.getLocale().getDisplayName()).thenComparing(Voice::getName));
            String saved = prefs.getString("voice", "");
            int selected = 0;
            List<String> names = new ArrayList<>();
            for (int i = 0; i < voices.size(); i++) {
                Voice v = voices.get(i);
                names.add(v.getLocale().getDisplayName() + " · " + v.getName());
                if (saved.equals(v.getName())) selected = i;
            }
            engine.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { main.post(() -> done(id)); }
                @Override public void onError(String id) { main.post(() -> failed(id)); }
                @Override public void onStop(String id, boolean interrupted) { main.post(() -> failed(id)); }
            });
            voice.setAdapter(new ArrayAdapter<>(host, android.R.layout.simple_spinner_dropdown_item, names));
            voice.setSelection(selected);
            voice.setOnItemSelectedListener(selection(this::changeVoice));
            play.setEnabled(true);
            resume.setEnabled(true);
            status.setText("Ready · offline voice");
        } catch (RuntimeException e) { status.setText(NO_VOICE); }
    }

    private void changeVoice() {
        if (closed || voices.isEmpty() || voice.getSelectedItemPosition() < 0) return;
        prefs.edit().putInt("speed", speed.getSelectedItemPosition())
                .putString("voice", voices.get(voice.getSelectedItemPosition()).getName()).apply();
        if (running && utterance != null) { interrupt(); speak(); }
    }

    private final AudioManager.OnAudioFocusChangeListener onFocus = change -> {
        if (change < 0) main.post(() -> { if (running) pause("Paused for another audio source"); });
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (running) pause("Audio output changed · paused");
        }
    };

    private boolean begin() {
        if (!allowed()) { dismiss(); return false; }
        try {
            if (!focus) focus = audio.requestAudioFocus(onFocus, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (!focus) { status.setText("Audio is busy. Try again."); return false; }
            if (!registered) {
                IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
                if (Build.VERSION.SDK_INT >= 33) host.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
                else host.registerReceiver(noisy, filter);
                registered = true;
            }
            running = true;
            if (personal) {
                Intent action = new Intent(host, ReadAloudService.class);
                if (Build.VERSION.SDK_INT >= 26) host.startForegroundService(action);
                else host.startService(action);
            }
            resume.setVisibility(View.GONE);
            play.setText("Pause");
            if (deadline == 0) startTimer();
            return true;
        } catch (RuntimeException e) { pause("Could not start playback. Reopen the reader."); return false; }
    }

    private void startTimer() {
        int index = Math.max(0, timer.getSelectedItemPosition());
        deadline = index == 0 ? 0 : SystemClock.elapsedRealtime() + MINUTES[index] * 60000L;
    }

    private void toggle() {
        if (running) { pause("Paused"); return; }
        if (!begin()) return;
        if (completed) { completed = false; load(start, 0); }
        else if (loaded == page && !chunks.isEmpty()) speak();
        else load(page, pending);
    }

    private void interrupt() {
        sequence++;
        utterance = null;
        if (engine != null) engine.stop();
    }

    private void pause(String message) {
        running = false;
        interrupt();
        if (focus) { audio.abandonAudioFocus(onFocus); focus = false; }
        if (registered) { host.unregisterReceiver(noisy); registered = false; }
        if (personal) host.stopService(new Intent(host, ReadAloudService.class));
        if (window != null) {
            window.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            status.setText(message);
            play.setText(completed ? "Replay from starting page" : "Play");
        }
    }

    private final Runnable guard = new Runnable() {
        @Override public void run() {
            if (!allowed()) { dismiss(); return; }
            if (deadline > 0 && SystemClock.elapsedRealtime() >= deadline) {
                deadline = 0;
                timer.setSelection(0);
                pause("Sleep timer ended");
            }
            main.postDelayed(this, 1000);
        }
    };

    private void load(int requested, int offset) {
        if (!allowed()) { dismiss(); return; }
        interrupt();
        if (requested >= total || requested < 0) {
            if (requested < 0) { load(0, 0); return; }
            completed = true;
            prefs.edit().remove(key + "page").remove(key + "part").apply();
            pause("End of book · no more readable pages");
            next.setEnabled(false);
            return;
        }
        int token = sequence;
        page = requested;
        pending = offset;
        loaded = -1;
        chunks = Collections.emptyList();
        position.setText("PDF page " + (requested + 1) + " of " + total);
        passage.setText("Looking for readable text…");
        previous.setEnabled(false);
        next.setEnabled(false);
        status.setText("Opening page…");
        worker.execute(() -> {
            try {
                List<String> result = ReadAloudText.chunks(read(requested));
                main.post(() -> {
                    if (closed || sequence != token) return;
                    if (!allowed()) { dismiss(); return; }
                    if (result.isEmpty()) {
                        load(requested + (offset == -1 && requested > 0 ? -1 : 1),
                                offset == -1 && requested > 0 ? -1 : 0);
                        return;
                    }
                    chunks = result;
                    loaded = requested;
                    part = ReadAloudText.position(offset, result.size());
                    present();
                    if (running) speak(); else status.setText("Paused");
                });
            } catch (Exception unavailable) {
                main.post(() -> {
                    if (!closed && sequence == token) {
                        pause("Page unavailable · retry or skip this page");
                        passage.setText("Open the original to check this page.");
                        next.setEnabled(requested + 1 < total);
                        previous.setEnabled(requested > 0);
                    }
                });
            }
        });
    }

    private String read(int requested) throws Exception {
        if (!source.isFile()) throw new java.io.IOException("Missing PDF");
        if (personal) {
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(index.getPath(), null, SQLiteDatabase.OPEN_READONLY);
                 Cursor row = db.rawQuery("SELECT content FROM pages WHERE docid=?",
                         new String[]{Integer.toString(requested + 1)})) {
                if (row.moveToFirst()) return row.getString(0);
            }
        }
        try (PDDocument book = PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly())) {
            PDFTextStripper text = new PDFTextStripper();
            text.setSortByPosition(true);
            text.setStartPage(requested + 1);
            text.setEndPage(requested + 1);
            return text.getText(book);
        }
    }

    private void present() {
        position.setText("PDF page " + (page + 1) + " of " + total + " · Passage " + (part + 1) + "/" + chunks.size());
        passage.setText(chunks.get(part));
        previous.setEnabled(page > 0 || part > 0);
        next.setEnabled(page + 1 < total || part + 1 < chunks.size());
    }

    private void speak() {
        if (!allowed()) { dismiss(); return; }
        if (!running || loaded != page || chunks.isEmpty()) return;
        try {
            Voice selected = voices.get(voice.getSelectedItemPosition());
            if (engine.setVoice(selected) != TextToSpeech.SUCCESS || engine.getVoice() == null
                    || !selected.getName().equals(engine.getVoice().getName()) || engine.getVoice().isNetworkConnectionRequired()
                    || engine.setSpeechRate(RATES[speed.getSelectedItemPosition()]) != TextToSpeech.SUCCESS) {
                pause(NO_VOICE);
                return;
            }
            prefs.edit().putInt(key + "page", page).putInt(key + "part", part).apply();
            status.setText("Reading aloud · offline voice");
            window.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            utterance = "passage-" + (++sequence);
            if (engine.speak(ReadAloudText.speak(chunks.get(part)), TextToSpeech.QUEUE_FLUSH,
                    new Bundle(), utterance) != TextToSpeech.SUCCESS) failed(utterance);
        } catch (RuntimeException unavailable) { pause(NO_VOICE); }
    }

    private void done(String id) {
        if (closed || !running || id == null || !id.equals(utterance)) return;
        utterance = null;
        if (!allowed()) { dismiss(); return; }
        if (part + 1 < chunks.size()) { part++; present(); speak(); }
        else load(page + 1, 0);
    }

    private void failed(String id) {
        if (running && id != null && id.equals(utterance)) pause("Speech interrupted. Check the downloaded voice, then play again.");
    }

    private void skip(int direction) {
        if (!allowed()) { dismiss(); return; }
        completed = false;
        interrupt();
        if (loaded == page && part + direction >= 0 && part + direction < chunks.size()) {
            part += direction;
            present();
            if (running) speak();
        } else load(page + direction, direction < 0 ? -1 : 0);
    }

    private void dismiss() {
        if (!closed) {
            close();
            if (window != null && window.isShowing()) window.dismiss();
        }
    }

    private void close() {
        if (closed) return;
        closed = true;
        pause("");
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if (engine != null) { engine.shutdown(); engine = null; }
        if (current == this) current = null;
        passage.setText("");
        chunks = Collections.emptyList();
    }
}
