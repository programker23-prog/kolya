package com.kolya.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.File;
import java.io.IOException;

public class ConfigLoader {

    private final ObjectMapper mapper = new ObjectMapper(new YAMLFactory());

    public AppConfig load(File yamlFile) throws IOException {
        return mapper.readValue(yamlFile, AppConfig.class);
    }
}
