package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kolya.store.Reminder;
import com.kolya.store.ReminderStore;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AddReminderToolTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private final ObjectMapper mapper = new ObjectMapper();
    private ReminderStore store;
    private AddReminderTool tool;

    @Before
    public void setUp() throws Exception {
        File file = new File(tempFolder.getRoot(), "reminders.json");
        store = new ReminderStore(file);
        tool = new AddReminderTool(store);
    }

    @Test
    public void persistsReminderAndConfirms() throws Exception {
        ObjectNode args = mapper.createObjectNode();
        args.put("text", "call Ivan");
        args.put("dueIso", "2026-08-14T10:00:00Z");

        ToolResult result = tool.execute(args);

        assertTrue(result.isSuccess());
        List<Reminder> reminders = store.list();
        assertEquals(1, reminders.size());
        assertEquals("call Ivan", reminders.get(0).getText());
        assertEquals("2026-08-14T10:00:00Z", reminders.get(0).getDueIso());
    }

    @Test(expected = ToolExecutionException.class)
    public void rejectsUnparseableDueIso() throws Exception {
        ObjectNode args = mapper.createObjectNode();
        args.put("text", "call Ivan");
        args.put("dueIso", "not-a-date");

        tool.execute(args);
    }

    @Test
    public void hasStableName() {
        assertEquals("add_reminder", tool.name());
    }
}
