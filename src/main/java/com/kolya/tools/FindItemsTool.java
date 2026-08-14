package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kolya.store.Reminder;
import com.kolya.store.ReminderStore;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

public class FindItemsTool implements Tool {

    private final ReminderStore store;
    private final ObjectMapper mapper = new ObjectMapper();

    public FindItemsTool(ReminderStore store) {
        this.store = store;
    }

    @Override
    public String name() {
        return "find_items";
    }

    @Override
    public String description() {
        return "Finds reminders whose text contains the given keyword (case-insensitive).";
    }

    @Override
    public JsonNode parametersSchema() {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        schema.putObject("properties").putObject("query").put("type", "string");
        schema.putArray("required").add("query");
        return schema;
    }

    @Override
    public ToolResult execute(JsonNode arguments) throws ToolExecutionException {
        String query = arguments.path("query").asText("");
        String needle = query.toLowerCase(Locale.ROOT);

        try {
            List<Reminder> reminders = store.list();
            ArrayNode items = mapper.createArrayNode();
            for (Reminder reminder : reminders) {
                if (reminder.getText() != null && reminder.getText().toLowerCase(Locale.ROOT).contains(needle)) {
                    ObjectNode item = items.addObject();
                    item.put("id", reminder.getId());
                    item.put("text", reminder.getText());
                    item.put("dueIso", reminder.getDueIso());
                }
            }
            ObjectNode content = mapper.createObjectNode();
            content.set("items", items);
            return ToolResult.success(content.toString());
        } catch (IOException e) {
            throw new ToolExecutionException("failed to read reminders", e);
        }
    }
}
