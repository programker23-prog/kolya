package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kolya.store.ReminderStore;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FindItemsToolTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private final ObjectMapper mapper = new ObjectMapper();
    private ReminderStore store;
    private FindItemsTool tool;

    @Before
    public void setUp() throws Exception {
        File file = new File(tempFolder.getRoot(), "reminders.json");
        store = new ReminderStore(file);
        store.add("call Ivan", "2026-08-14T10:00:00Z");
        store.add("buy groceries", "2026-08-15T09:00:00Z");
        store.add("call the dentist", "2026-08-16T09:00:00Z");
        tool = new FindItemsTool(store);
    }

    @Test
    public void returnsMatchingSubsetByKeyword() throws Exception {
        ObjectNode args = mapper.createObjectNode();
        args.put("query", "call");

        ToolResult result = tool.execute(args);

        assertTrue(result.isSuccess());
        JsonNode content = mapper.readTree(result.getContent());
        ArrayNode items = (ArrayNode) content.get("items");
        assertEquals(2, items.size());
    }

    @Test
    public void returnsEmptyListWhenNoMatch() throws Exception {
        ObjectNode args = mapper.createObjectNode();
        args.put("query", "nonexistent-keyword");

        ToolResult result = tool.execute(args);

        JsonNode content = mapper.readTree(result.getContent());
        assertEquals(0, content.get("items").size());
    }

    @Test
    public void hasStableName() {
        assertEquals("find_items", tool.name());
    }
}
