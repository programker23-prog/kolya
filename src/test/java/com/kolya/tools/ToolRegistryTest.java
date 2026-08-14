package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kolya.llm.ToolSpec;
import org.junit.Test;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ToolRegistryTest {

    @Test
    public void registersAndFindsToolsByName() {
        ToolRegistry registry = new ToolRegistry();
        Tool dateTool = new CurrentDateTimeTool(Clock.systemUTC());
        registry.register(dateTool);

        Optional<Tool> found = registry.find("current_datetime");
        assertTrue(found.isPresent());
        assertEquals(dateTool, found.get());
    }

    @Test
    public void findReturnsEmptyForUnknownTool() {
        ToolRegistry registry = new ToolRegistry();
        assertFalse(registry.find("nonexistent").isPresent());
    }

    @Test
    public void toToolSpecsIncludesAllRegisteredTools() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(new CurrentDateTimeTool(Clock.systemUTC()));
        registry.register(new StubTool());

        List<ToolSpec> specs = registry.toToolSpecs();

        assertEquals(2, specs.size());
        assertTrue(specs.stream().anyMatch(s -> s.getName().equals("current_datetime")));
        assertTrue(specs.stream().anyMatch(s -> s.getName().equals("stub_tool")));
    }

    private static class StubTool implements Tool {
        private final ObjectMapper mapper = new ObjectMapper();

        @Override
        public String name() {
            return "stub_tool";
        }

        @Override
        public String description() {
            return "a stub tool for registry tests";
        }

        @Override
        public JsonNode parametersSchema() {
            return mapper.createObjectNode();
        }

        @Override
        public ToolResult execute(JsonNode arguments) {
            return ToolResult.success("{}");
        }
    }
}
