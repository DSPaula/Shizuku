package dev.dspaula.ext.core.diagnostics;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Thread-safe bounded ring buffer for extension and lifecycle diagnostics.
 */
public final class DiagnosticLog {

    public static final int DEFAULT_MAX_ENTRIES = 250;
    private static final long MAX_FILE_BYTES = 128L * 1024L;

    public static final class Entry {
        private final String formattedLine;

        public Entry(String formattedLine) {
            this.formattedLine = formattedLine;
        }

        public String getFormattedLine() {
            return formattedLine;
        }
    }

    private final int maxEntries;
    private final Deque<Entry> entries = new ArrayDeque<>();
    private File persistenceFile;

    public DiagnosticLog() {
        this(DEFAULT_MAX_ENTRIES);
    }

    public DiagnosticLog(int maxEntries) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        this.maxEntries = maxEntries;
    }

    public synchronized void bindFile(File file) {
        this.persistenceFile = file;
        if (file == null || !file.exists()) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    appendBounded(new Entry(line));
                }
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void log(String tag, String message) {
        if (message == null) {
            return;
        }
        String safeTag = (tag == null || tag.trim().isEmpty()) ? "Ext" : tag.trim();
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT);
        String line = "[" + fmt.format(new Date()) + "] [" + safeTag + "] " + message;
        appendBounded(new Entry(line));
        persistLine(line);
    }

    public synchronized List<Entry> getEntries() {
        return new ArrayList<>(entries);
    }

    public synchronized String formatAll() {
        if (entries.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Entry entry : entries) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(entry.getFormattedLine());
        }
        return sb.toString();
    }

    public synchronized void clear() {
        entries.clear();
        if (persistenceFile != null && persistenceFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            persistenceFile.delete();
        }
    }

    private void appendBounded(Entry entry) {
        while (entries.size() >= maxEntries) {
            entries.removeFirst();
        }
        entries.addLast(entry);
    }

    private void persistLine(String line) {
        if (persistenceFile == null) {
            return;
        }
        try {
            File parent = persistenceFile.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            boolean rewrite = persistenceFile.exists() && persistenceFile.length() > MAX_FILE_BYTES;
            if (rewrite) {
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(new FileOutputStream(persistenceFile, false), StandardCharsets.UTF_8))) {
                    for (Entry entry : entries) {
                        writer.write(entry.getFormattedLine());
                        writer.newLine();
                    }
                }
            } else {
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(new FileOutputStream(persistenceFile, true), StandardCharsets.UTF_8))) {
                    writer.write(line);
                    writer.newLine();
                }
            }
        } catch (Exception ignored) {
        }
    }
}
