package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CurrentDateTimeToolTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    public void returnsExactIsoInstantFromInjectedClock() throws Exception {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-08-13T10:00:00Z"), ZoneOffset.UTC);
        CurrentDateTimeTool tool = new CurrentDateTimeTool(fixedClock);

        ObjectNode emptyArgs = mapper.createObjectNode();
        ToolResult result = tool.execute(emptyArgs);

        assertTrue(result.isSuccess());
        JsonNode content = mapper.readTree(result.getContent());
        assertEquals("2026-08-13T10:00:00Z", content.get("now").asText());
    }

    @Test
    public void hasStableNameAndDescription() {
        CurrentDateTimeTool tool = new CurrentDateTimeTool(Clock.systemUTC());
        assertEquals("current_datetime", tool.name());
        assertTrue(tool.description().length() > 0);
    }
}
