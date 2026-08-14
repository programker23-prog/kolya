package com.kolya.store;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.type.CollectionType;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ReminderStore {

    private final File file;
    private final ObjectMapper mapper = new ObjectMapper();
    private final CollectionType listType =
            mapper.getTypeFactory().constructCollectionType(List.class, Reminder.class);

    public ReminderStore(File file) {
        this.file = file;
    }

    public synchronized List<Reminder> list() throws IOException {
        if (!file.exists() || file.length() == 0) {
            return new ArrayList<>();
        }
        return mapper.readValue(file, listType);
    }

    public synchronized Reminder add(String text, String dueIso) throws IOException {
        List<Reminder> reminders = list();
        Reminder reminder = new Reminder(UUID.randomUUID().toString(), text, dueIso);
        reminders.add(reminder);
        writeAtomically(reminders);
        return reminder;
    }

    private void writeAtomically(List<Reminder> reminders) throws IOException {
        File parent = file.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        File tempFile = File.createTempFile("reminders", ".tmp", parent);
        mapper.writeValue(tempFile, reminders);
        Files.move(tempFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
