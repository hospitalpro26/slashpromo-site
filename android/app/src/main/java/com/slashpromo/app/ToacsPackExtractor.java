package com.slashpromo.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Extract only approved filenames into a new, empty private staging directory.
 * Caller owns cleanup on failure and must validate against trusted metadata
 * before promoting the directory to installed storage.
 */
final class ToacsPackExtractor {
    private static final long MAX_TOTAL = 256L * 1024 * 1024;
    private static final long MAX_FILE = 32L * 1024 * 1024;
    private static final int MAX_ENTRIES = 1002;
    private ToacsPackExtractor() {}

    static void extract(File archive, File staging, ToacsCategory category) throws IOException {
        if (!archive.isFile() || archive.length() <= 0 || archive.length() > MAX_TOTAL)
            throw new IOException("Invalid archive size");
        if (!staging.isDirectory() && !staging.mkdirs()) throw new IOException("Cannot create staging");
        String[] children = staging.list();
        if (children == null || children.length != 0) throw new IOException("Staging must be empty");
        File root = staging.getCanonicalFile();
        Set<String> names = new HashSet<>();
        long total = 0;
        boolean stations = false;
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(archive))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            int entries = 0;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (++entries > MAX_ENTRIES || !names.add(name)) throw new IOException("Invalid archive entries");
                boolean clinical = category.hasImages() || category.isTips();
                if (entry.isDirectory()) {
                    if (!clinical || !name.equals(category.id + "/")) throw new IOException("Unexpected directory");
                    zip.closeEntry();
                    continue;
                }
                boolean stationFile = name.equals(category.stationFileName());
                boolean allowed = stationFile || category.acceptsImage(name) || category.acceptsOriginalPdf(name)
                        || category.acceptsScenarioImage(name);
                if (!allowed) throw new IOException("Unexpected archive filename");
                File output = new File(root, name).getCanonicalFile();
                if (!output.getPath().startsWith(root.getPath() + File.separator) || output.exists())
                    throw new IOException("Unsafe output path");
                File parent = output.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create pack directory");
                long size = 0;
                long fileLimit = stationFile ? 4L * 1024 * 1024 : MAX_FILE;
                try (FileOutputStream out = new FileOutputStream(output)) {
                    int count;
                    while ((count = zip.read(buffer)) != -1) {
                        size += count;
                        total += count;
                        if (size > fileLimit || total > MAX_TOTAL) throw new IOException("Archive expansion limit exceeded");
                        out.write(buffer, 0, count);
                    }
                }
                if (size == 0) throw new IOException("Empty pack file");
                if (stationFile) stations = true;
                zip.closeEntry();
            }
        }
        if (!stations) throw new IOException("Missing station JSON");
    }
}
