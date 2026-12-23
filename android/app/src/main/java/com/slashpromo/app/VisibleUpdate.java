package com.slashpromo.app;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.function.IntConsumer;
import javax.net.ssl.SSLException;

/** One user-started APK transfer. The worker holds no Activity or view references. */
final class VisibleUpdate implements Runnable {
    interface Attempt { boolean download(IntConsumer progress) throws Exception; }
    interface Delay { void waitFor(long millis) throws InterruptedException; }

    private static final long[] DELAYS = {1000, 2000, 4000, 8000, 15000};
    final long version;
    final String digest;
    private final Attempt attempt;
    private final Delay delay;
    private final Thread worker = new Thread(this, "Slashview visible update");
    private int percent = -1;
    volatile String message = "Connecting to the official download…";
    volatile boolean verifying;
    volatile boolean finished;
    boolean verified;
    Exception failure;

    VisibleUpdate(long version, String digest, Attempt attempt, Delay delay) {
        this.version = version;
        this.digest = digest;
        this.attempt = attempt;
        this.delay = delay;
    }

    void start() { worker.start(); }
    void handOff() { worker.interrupt(); }

    private void progress(int n) {
        verifying = n < 0;
        if (verifying) message = "Verifying the update…";
        else {
            percent = Math.min(99, n);
            message = "Downloading · " + percent + "%";
        }
    }

    private static boolean temporary(IOException error) {
        if (error instanceof UpdateActivity.InvalidUpdate || error instanceof SSLException) return false;
        if (error instanceof InterruptedIOException) return error instanceof SocketTimeoutException;
        String why = error.getMessage();
        if (why == null) return true;
        if (why.startsWith("HTTP ")) return why.matches("HTTP (408|429|5[0-9]{2})");
        return !why.equals("Untrusted update address") && !why.equals("Missing redirect")
                && !why.equals("Too many redirects") && !why.equals("Invalid update range")
                && !why.equals("Cannot create update directory");
    }

    @Override public void run() {
        try {
            for (int retry = 0; ; retry++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                try {
                    if (!attempt.download(this::progress)) throw new IOException("Update in progress");
                    verified = true;
                    return;
                } catch (IOException error) {
                    if (Thread.currentThread().isInterrupted() || verifying || !temporary(error)
                            || retry == DELAYS.length) throw error;
                    long ms = DELAYS[retry];
                    message = (percent < 0 ? "" : percent + "% saved · ")
                            + "Retrying automatically in " + ms / 1000 + "s ("
                            + (retry + 1) + "/" + DELAYS.length + ")";
                    delay.waitFor(ms);
                }
            }
        } catch (Exception stopped) {
            failure = stopped;
        } finally {
            finished = true;
        }
    }
}
