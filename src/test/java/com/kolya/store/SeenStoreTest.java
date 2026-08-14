package com.kolya.store;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SeenStoreTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void containsIsFalseUntilMarkedSeen() throws Exception {
        SeenStore store = new SeenStore(new File(tempFolder.getRoot(), "seen.txt"));

        assertFalse(store.contains("entry-123"));
        store.markSeen("entry-123");
        assertTrue(store.contains("entry-123"));
    }

    @Test
    public void survivesRestart_loadsFromDisk() throws Exception {
        File file = new File(tempFolder.getRoot(), "seen.txt");

        SeenStore firstProcess = new SeenStore(file);
        firstProcess.markSeen("entry-123");

        // Simulate a process restart: a brand-new instance reading the same file.
        SeenStore secondProcess = new SeenStore(file);

        assertTrue(secondProcess.contains("entry-123"));
    }

    @Test
    public void keyedByEntryIdNotContent() throws Exception {
        SeenStore store = new SeenStore(new File(tempFolder.getRoot(), "seen.txt"));

        store.markSeen("entry-A");

        // Different id, identical "content" is irrelevant here since SeenStore never sees
        // content at all -- it only ever stores/queries ids. A different id is unseen.
        assertFalse(store.contains("entry-B"));

        // The same id marked seen once must still read as seen on repeated checks,
        // regardless of anything about the underlying email having changed.
        assertTrue(store.contains("entry-A"));
    }

    @Test
    public void sizeReflectsMarkedCount() throws Exception {
        SeenStore store = new SeenStore(new File(tempFolder.getRoot(), "seen.txt"));

        assertEquals(0, store.size());
        store.markSeen("entry-A");
        store.markSeen("entry-B");
        store.markSeen("entry-A");

        assertEquals(2, store.size());
    }
}
