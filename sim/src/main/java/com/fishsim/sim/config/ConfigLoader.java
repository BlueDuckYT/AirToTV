package com.fishsim.sim.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Loads a {@link SimConfig} from a JSON file (SPEC.md §3.4). */
public final class ConfigLoader {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ConfigLoader() {
    }

    public static SimConfig load(Path path) {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            SimConfig config = GSON.fromJson(reader, SimConfig.class);
            if (config == null) {
                throw new ConfigLoadException("Config file is empty: " + path);
            }
            config.validate();
            return config;
        } catch (IOException e) {
            throw new ConfigLoadException("Could not read config file: " + path, e);
        } catch (JsonSyntaxException e) {
            throw new ConfigLoadException("Malformed JSON in config file: " + path, e);
        }
    }

    public static final class ConfigLoadException extends RuntimeException {
        public ConfigLoadException(String message) {
            super(message);
        }

        public ConfigLoadException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
