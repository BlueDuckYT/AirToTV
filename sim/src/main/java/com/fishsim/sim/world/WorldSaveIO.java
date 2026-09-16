package com.fishsim.sim.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads/writes a {@link WorldSave} to JSON (SPEC.md §9), mirroring {@code ConfigLoader}'s pattern. */
final class WorldSaveIO {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private WorldSaveIO() {
    }

    static void write(Path path, WorldSave save) {
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            GSON.toJson(save, writer);
        } catch (IOException e) {
            throw new WorldSaveException("Could not write save file: " + path, e);
        }
    }

    static WorldSave read(Path path) {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            WorldSave save = GSON.fromJson(reader, WorldSave.class);
            if (save == null) {
                throw new WorldSaveException("Save file is empty: " + path);
            }
            return save;
        } catch (IOException e) {
            throw new WorldSaveException("Could not read save file: " + path, e);
        } catch (JsonSyntaxException e) {
            throw new WorldSaveException("Malformed JSON in save file: " + path, e);
        }
    }

    public static final class WorldSaveException extends RuntimeException {
        public WorldSaveException(String message) {
            super(message);
        }

        public WorldSaveException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
