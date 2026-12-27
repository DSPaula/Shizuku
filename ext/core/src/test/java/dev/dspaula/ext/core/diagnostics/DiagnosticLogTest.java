package dev.dspaula.ext.core.diagnostics;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DiagnosticLogTest {

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void nonPositiveMaxEntriesThrows() {
        assertThrows(IllegalArgumentException.class, () -> new DiagnosticLog(0));
        assertThrows(IllegalArgumentException.class, () -> new DiagnosticLog(-5));
    }

    @Test
    public void logIgnoresNullMessageAndDefaultsBlankTag() {
        DiagnosticLog log = new DiagnosticLog(10);
        log.log("Test", null);
        assertTrue(log.getEntries().isEmpty());

        log.log("   ", "hello");
        List<DiagnosticLog.Entry> entries = log.getEntries();
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).getFormattedLine().contains("[Ext] hello"));
    }

    @Test
    public void ringBufferRetainsOnlyMostRecentEntries() {
        DiagnosticLog log = new DiagnosticLog(3);
        log.log("Tag", "one");
        log.log("Tag", "two");
        log.log("Tag", "three");
        log.log("Tag", "four");

        List<DiagnosticLog.Entry> entries = log.getEntries();
        assertEquals(3, entries.size());
        assertFalse(log.formatAll().contains("one"));
        assertTrue(entries.get(0).getFormattedLine().endsWith("two"));
        assertTrue(entries.get(2).getFormattedLine().endsWith("four"));
    }

    @Test
    public void persistenceLoadsExistingLogsAndClearDeletesFile() throws Exception {
        File file = new File(tempFolder.getRoot(), "diagnostics.log");

        DiagnosticLog writer = new DiagnosticLog(10);
        writer.bindFile(file);
        writer.log("Boot", "First event");
        writer.log("Watchdog", "Second event");
        assertTrue(file.exists());

        DiagnosticLog reader = new DiagnosticLog(10);
        reader.bindFile(file);
        assertEquals(2, reader.getEntries().size());
        assertTrue(reader.formatAll().contains("[Boot] First event"));
        assertTrue(reader.formatAll().contains("[Watchdog] Second event"));

        reader.clear();
        assertTrue(reader.getEntries().isEmpty());
        assertEquals("", reader.formatAll());
        assertFalse(file.exists());
    }
}
