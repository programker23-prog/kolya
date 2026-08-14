package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kolya.store.Reminder;
import com.kolya.store.ReminderStore;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;

public class AddReminderTool implements Tool {

    private final ReminderStore store;
    private final ObjectMapper mapper = new ObjectMapper();

    public AddReminderTool(ReminderStore store) {
        this.store = store;
    }

    @Override
    public String name() {
        return "add_reminder";
    }

    @Override
    public String description() {
        return "Adds a reminder with free-text content and an ISO-8601 due date/time.";
    }

    @Override
    public JsonNode parametersSchema() {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("text").put("type", "string");
        properties.putObject("dueIso").put("type", "string");
        schema.putArray("required").add("text").add("dueIso");
        return schema;
    }

    @Override
    public ToolResult execute(JsonNode arguments) throws ToolExecutionException {
        String text = arguments.path("text").asText(null);
        String dueIso = arguments.path("dueIso").asText(null);
        if (text == null || dueIso == null) {
            throw new ToolExecutionException("add_reminder requires 'text' and 'dueIso' arguments");
        }
        try {
            Instant.parse(dueIso);
        } catch (DateTimeParseException e) {
            throw new ToolExecutionException("dueIso is not a valid ISO-8601 instant: " + dueIso, e);
        }

        try {
            Reminder reminder = store.add(text, dueIso);
            ObjectNode content = mapper.createObjectNode();
            content.put("id", reminder.getId());
            content.put("confirmed", true);
            return ToolResult.success(content.toString());
        } catch (IOException e) {
            throw new ToolExecutionException("failed to persist reminder", e);
        }
    }
}
