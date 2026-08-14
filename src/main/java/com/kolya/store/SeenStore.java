package com.kolya.store;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Idempotency store keyed by EntryID/Message-ID. A flat append-only file, loaded into
 * memory on construction, so it survives process restarts without ever rewriting history.
 */
public class SeenStore {

    private final File file;
    private final Set<String> seenIds = new LinkedHashSet<>();

    public SeenStore(File file) {
        this.file = file;
        load();
    }

    private void load() {
        if (!file.exists()) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            for (String line : lines) {
                if (!line.isEmpty()) {
                    seenIds.add(line);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed to load seen-store from " + file, e);
        }
    }

    public synchronized boolean contains(String id) {
        return seenIds.contains(id);
    }

    public synchronized int size() {
        return seenIds.size();
    }

    public synchronized void markSeen(String id) throws IOException {
        if (seenIds.contains(id)) {
            return;
        }
        File parent = file.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file, true))) {
            writer.write(id);
            writer.newLine();
            writer.flush();
        }
        seenIds.add(id);
    }
}
