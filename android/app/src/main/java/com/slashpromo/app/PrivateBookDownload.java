package com.slashpromo.app;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import javax.net.ssl.HttpsURLConnection;

final class PrivateBookDownload {
    static final int PIECE = 4 * 1024 * 1024;

    enum Part {
        DAVIDSON(BookEdition.DAVIDSON, "study", 65039055L, "732af5986f771b7f248439e2367204ad51ab11aff964c81766ecefb2abc565a8"),
        CMDT(BookEdition.CMDT, "study", 118112758L, "25a1b15d53a85b132d593339cf263142634c8945812583a4340fcfa08aeb20c0"),
        OXFORD_PRINT(BookEdition.OXFORD, "print", 57355156L, OxfordTopicStudy.PDF_HASH),
        OXFORD_STUDY(BookEdition.OXFORD, "study", 45009358L, OxfordTopicStudy.PACK_HASH);

        final BookEdition edition;
        final String type, hash;
        final long bytes;
        Part(BookEdition edition, String type, long bytes, String hash) {
            this.edition = edition; this.type = type; this.bytes = bytes; this.hash = hash;
        }
    }

    interface Source { InputStream open(int piece, int length) throws Exception; }
    interface Running { boolean active(); }
    interface Progress {
        void update(long received);
        default void verifying() { }
        default void installing() { }
    }
    interface Installer { void install(Part part, File verified) throws Exception; }

    static InputStream open(AccountClient client, String token, Part part, int piece, int length, long size) throws Exception {
        if (!token.equals(client.session())) throw new InterruptedIOException();
        HttpsURLConnection c = client.bookConnection(part, piece, token, size);
        try {
            int status = c.getResponseCode();
            if (status == 401 || status == 403) throw new AccessChanged();
            int declared = c.getContentLength();
            if (status != 200 || (declared >= 0 && declared != length))
                throw new IOException("This download is unavailable. Try again to resume.");
            return new java.io.FilterInputStream(c.getInputStream()) {
                @Override public void close() throws IOException { try {super.close();} finally {c.disconnect();} }
            };
        } catch (Exception error) { c.disconnect(); throw error; }
    }
    static final class AccessChanged extends IOException { }

    // Only complete pieces survive an interruption. The edition digest is checked again before installation.
    static void receive(File file, long size, String hash, Source source, Running running, Progress progress) throws Exception {
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            long at = out.length();
            if (at > size) at = 0;
            if (at != size) at -= at % PIECE;
            out.setLength(at);
            out.seek(at);
            progress.update(at);
            byte[] buffer = new byte[65536];
            while (at < size) {
                if (!running.active()) throw new InterruptedIOException();
                int length = (int)Math.min(PIECE, size - at);
                try (InputStream input = source.open((int)(at / PIECE), length)) {
                    int left = length;
                    long lastProgress = System.nanoTime() / 1_000_000L - 250;
                    while (left > 0) {
                        if (!running.active()) throw new InterruptedIOException();
                        int n = input.read(buffer, 0, Math.min(left, buffer.length));
                        if (n <= 0) throw new IOException("Download interrupted. Tap download to resume.");
                        out.write(buffer, 0, n); left -= n;
                        long now = System.nanoTime() / 1_000_000L;
                        if (left == 0 || now - lastProgress >= 250) {
                            progress.update(at + length - left); lastProgress = now;
                        }
                    }
                    if (input.read() != -1) throw new IOException("Unexpected download size.");
                } catch (Exception interrupted) {
                    out.setLength(at); throw interrupted;
                }
                at += length;
                out.getFD().sync();
                progress.update(at);
            }
            if (!running.active()) throw new InterruptedIOException();
            progress.verifying();
            if (!hash.equals(OxfordTopicStudy.digest(file))) {
                out.setLength(0);
                throw new IOException("The file did not pass its integrity check. Download it again.");
            }
        }
    }

    static void install(File cacheRoot, AccountClient client, String account, String token,
                        Part part, BookRefresh latest, Running running, Progress progress, Installer installer) throws Exception {
        if (!account.matches("[a-f0-9]{32}")) throw new AccessChanged();
        File folder = new File(cacheRoot, account);
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) throw new IOException("Private storage unavailable.");
        File file = new File(folder, latest.sha + ".part");
        try (RandomAccessFile guard = new RandomAccessFile(new File(folder, latest.sha+".lock"), "rw");
             FileLock lock = guard.getChannel().tryLock()) {
            if (lock == null) throw new IOException("This download is already open.");
            receive(file, latest.size, latest.sha, (n, length) -> open(client, token, part, n, length, latest.size), running, progress);
            if (!running.active() || !token.equals(client.session())) throw new InterruptedIOException();
            AccountClient.Result access = client.request(part.edition.access, null, token);
            if (access.status == 401 || access.status == 403 || (access.ok() &&
                    (!"approved".equals(access.body.optString("status")) || !account.equals(access.body.optString("accountId")))))
                throw new AccessChanged();
            if (!access.ok()) throw new IOException("Reconnect to finish verifying your download.");
            if (!running.active() || !token.equals(client.session())) throw new InterruptedIOException();
            progress.installing();
            installer.install(part,file);
            if (file.exists()) file.delete();
        } catch (java.nio.channels.OverlappingFileLockException busy) {
            throw new IOException("This download is already open.");
        }
    }
    private PrivateBookDownload() {}
}
