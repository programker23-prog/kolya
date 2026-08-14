package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;

public class CurrentDateTimeTool implements Tool {

    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper();

    public CurrentDateTimeTool(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String name() {
        return "current_datetime";
    }

    @Override
    public String description() {
        return "Returns the current date and time in ISO-8601 UTC.";
    }

    @Override
    public JsonNode parametersSchema() {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        schema.putObject("properties");
        return schema;
    }

    @Override
    public ToolResult execute(JsonNode arguments) {
        Instant now = Instant.now(clock);
        ObjectNode content = mapper.createObjectNode();
        content.put("now", now.toString());
        return ToolResult.success(content.toString());
    }
}
